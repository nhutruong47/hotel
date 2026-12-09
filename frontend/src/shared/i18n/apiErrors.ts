import { ApiError } from '../api/client';
import type { Lang } from '../settings/SettingsContext';
import { interpolate } from './format';
import type { TranslationKey } from './hooks';

/**
 * The backend answers in two languages: business rules (booking, voucher, review)
 * carry a Vietnamese message, the global handler (validation, auth, rate limit,
 * 5xx) carries an English one. Guests must read errors in the language they chose,
 * so we translate by error *code* and only show the server's own text when it is
 * already in the guest's language.
 */

/** Error code → message key. Messages may use `{n}`, filled from the first number in the server text. */
export const API_ERROR_KEYS: Record<string, TranslationKey> = {
  ROOM_UNAVAILABLE: 'errors.api.roomUnavailable',
  BOOKING_CONFLICT: 'errors.api.roomUnavailable',
  ROOM_IN_MAINTENANCE: 'errors.api.roomMaintenance',
  MIN_STAY_NOT_MET: 'errors.api.minStay',
  MAX_STAY_EXCEEDED: 'errors.api.maxStay',
  GUEST_LIMIT_EXCEEDED: 'errors.api.guestLimit',
  INVALID_GUEST_COUNT: 'errors.api.guestCount',
  INVALID_DATE: 'errors.api.invalidDate',
  RANGE_TOO_LARGE: 'errors.api.rangeTooLarge',
  VOUCHER_INVALID: 'errors.api.voucherInvalid',
  INVALID_VOUCHER: 'errors.api.voucherInvalid',
  VOUCHER_ERROR: 'errors.api.voucherInvalid',
  VOUCHER_EXHAUSTED: 'errors.api.voucherExhausted',
  PROMOTION_EXHAUSTED: 'errors.api.voucherExhausted',
  PROMOTION_INVALID_FOR_ROOM: 'errors.api.promotionRoom',
  PROMOTION_MIN_NIGHTS_NOT_MET: 'errors.api.promotionMinNights',
  PROMOTION_MIN_AMOUNT_NOT_MET: 'errors.api.promotionMinAmount',
  HOLD_EXPIRED: 'errors.api.holdExpired',
  ALREADY_REVIEWED: 'errors.api.alreadyReviewed',
  REVIEW_NOT_ALLOWED: 'errors.api.reviewNotAllowed',
  INVALID_RATING: 'errors.api.invalidRating',
  ALREADY_CANCELLED: 'errors.api.alreadyCancelled',
  ALREADY_COMPLETED: 'errors.api.cannotCancelCompleted',
  EMAIL_TAKEN: 'errors.api.emailTaken',
  EMAIL_EXISTS: 'errors.api.emailTaken',
  INVALID_EMAIL: 'errors.api.emailInvalid',
  WEAK_PASSWORD: 'errors.api.weakPassword',
  PASSWORD_MISMATCH: 'errors.api.passwordMismatch',
  INVALID_CURRENT_PASSWORD: 'errors.api.currentPasswordWrong',
  FILE_STORAGE_ERROR: 'errors.api.avatarInvalid',
  FILE_TOO_LARGE: 'errors.api.fileTooLarge',
  INVALID_PREFERENCES: 'errors.api.validation',
  // Sign-in, sign-up, password reset and email verification (AuthApi, UserService, ProfileService).
  INVALID_CREDENTIALS: 'errors.api.invalidCredentials',
  LOCKED: 'errors.api.accountLocked',
  USERNAME_TAKEN: 'errors.api.usernameTaken',
  USERNAME_EXISTS: 'errors.api.usernameTaken',
  INVALID_USERNAME: 'errors.api.usernameInvalid',
  REGISTRATION_UNAVAILABLE: 'errors.api.registrationUnavailable',
  INVALID_TOKEN: 'errors.api.linkInvalid',
  EXPIRED_TOKEN: 'errors.api.linkExpired',
  VALIDATION_FAILED: 'errors.api.validation',
  VALIDATION_ERROR: 'errors.api.validation',
  BAD_REQUEST: 'errors.api.validation',
  UNAUTHORIZED: 'errors.api.loginRequired',
  HTTP_401: 'errors.api.loginRequired',
  FORBIDDEN: 'errors.api.forbidden',
  HTTP_403: 'errors.api.forbidden',
  CSRF_TOKEN_INVALID: 'errors.api.forbidden',
  RESOURCE_NOT_FOUND: 'errors.api.notFound',
  HTTP_404: 'errors.api.notFound',
  RATE_LIMIT_EXCEEDED: 'errors.api.rateLimited',
  HTTP_429: 'errors.api.rateLimited',
  CONFLICT: 'errors.api.conflict',
  CONCURRENCY_CONFLICT: 'errors.api.conflict',
  INVALID_STATE: 'errors.api.conflict',
  INVALID_BOOKING_STATE: 'errors.api.conflict',
  PAYMENT_ERROR: 'errors.api.payment',
  STRIPE_ERROR: 'errors.api.payment',
  PRICE_CONFIGURATION_INVALID: 'errors.api.payment',
  EXTERNAL_SERVICE_ERROR: 'errors.api.unavailable',
  SERVICE_UNAVAILABLE: 'errors.api.unavailable',
  HTTP_502: 'errors.api.unavailable',
  HTTP_503: 'errors.api.unavailable',
  HTTP_504: 'errors.api.unavailable',
};

/** Messages the global handler uses when it has nothing specific to say. */
const GENERIC_SERVER_MESSAGES = new Set([
  'an unexpected error occurred',
  'validation failed',
  'authentication required',
  'access denied',
  'too many requests',
  'request failed',
  'internal server error',
]);

const VIETNAMESE_LETTERS = /[ăâđêôơưáàảãạấầẩẫậắằẳẵặéèẻẽẹếềểễệíìỉĩịóòỏõọốồổỗộớờởỡợúùủũụứừửữựýỳỷỹỵ]/i;

/** True when the text contains Vietnamese-only letters. */
export function looksVietnamese(text: string): boolean {
  return VIETNAMESE_LETTERS.test(text);
}

/** True when the text is written in the guest's language and says something specific. */
function speaksGuestLanguage(text: string, lang: Lang): boolean {
  const trimmed = text.trim();
  if (!trimmed) return false;
  if (lang === 'vi') return looksVietnamese(trimmed);
  if (looksVietnamese(trimmed)) return false;
  const normalized = trimmed.toLowerCase().replace(/[.!]+$/, '');
  return !GENERIC_SERVER_MESSAGES.has(normalized) && !/^request failed \(\d{3}\)$/.test(normalized);
}

/**
 * A server-provided sentence (for example a voucher validation message), or the
 * fallback when that sentence is not in the guest's language.
 */
export function serverText(message: string | null | undefined, lang: Lang, fallback: string): string {
  return message && speaksGuestLanguage(message, lang) ? message.trim() : fallback;
}

function isNetworkFailure(error: unknown): boolean {
  return error instanceof TypeError && /fetch|network|load failed/i.test(error.message);
}

type Translate = (key: TranslationKey) => string;

/**
 * The message to show a guest for a failed request.
 *
 * Vietnamese: the server's Vietnamese sentence is the most specific, so it wins;
 * otherwise the translation for the error code; otherwise the generic message.
 * English: the translation for the error code (numbers such as minimum nights are
 * carried over from the server text); otherwise an English server message that
 * says something specific; otherwise the generic message.
 *
 * `fallback` replaces the generic message when the screen has a more useful one
 * (e.g. "Could not send your review").
 */
export function apiErrorMessage(error: unknown, lang: Lang, t: Translate, fallback?: string): string {
  const generic = fallback ?? t('errors.somethingWentWrong');
  if (isNetworkFailure(error)) return t('errors.api.network');
  if (!(error instanceof ApiError)) {
    // Errors thrown by our own code (e.g. "Checkout URL not received") are not guest-facing copy.
    return generic;
  }

  const message = typeof error.message === 'string' ? error.message : '';
  if (lang === 'vi' && speaksGuestLanguage(message, lang)) return message.trim();

  const key = API_ERROR_KEYS[error.code];
  if (key) {
    const template = t(key);
    if (!template.includes('{n}')) return template;
    const number = message.match(/\d[\d.,]*/)?.[0];
    if (number) return interpolate(template, { n: number });
  }

  return serverText(message, lang, generic);
}
