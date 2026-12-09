import { describe, expect, it } from 'vitest';
import { ApiError } from '../../api/client';
import { API_ERROR_KEYS, apiErrorMessage, looksVietnamese, serverText } from '../apiErrors';
import { translations } from '../translations';
import type { TranslationKey } from '../hooks';

function translator(lang: 'vi' | 'en') {
  return (key: TranslationKey): string =>
    key.split('.').reduce<any>((node, part) => node?.[part], translations[lang]) ?? key;
}

const vi = translator('vi');
const en = translator('en');

describe('looksVietnamese', () => {
  it('spots Vietnamese letters and ignores plain English', () => {
    expect(looksVietnamese('Phòng đã được đặt trong khoảng thời gian này')).toBe(true);
    expect(looksVietnamese('Validation failed')).toBe(false);
    expect(looksVietnamese('Room 101 is unavailable')).toBe(false);
  });
});

describe('serverText', () => {
  it('keeps a server sentence only when it is in the guest language', () => {
    expect(serverText('Voucher không hợp lệ', 'vi', 'fallback')).toBe('Voucher không hợp lệ');
    expect(serverText('Voucher không hợp lệ', 'en', 'fallback')).toBe('fallback');
    expect(serverText('Code expired yesterday', 'en', 'fallback')).toBe('Code expired yesterday');
    expect(serverText('Code expired yesterday', 'vi', 'fallback')).toBe('fallback');
    expect(serverText(undefined, 'vi', 'fallback')).toBe('fallback');
    expect(serverText('   ', 'en', 'fallback')).toBe('fallback');
  });
});

describe('apiErrorMessage', () => {
  const minStay = new ApiError(422, 'MIN_STAY_NOT_MET', 'Villa yêu cầu lưu trú tối thiểu 3 đêm');

  it('shows the Vietnamese business message as-is to Vietnamese guests', () => {
    expect(apiErrorMessage(minStay, 'vi', vi)).toBe('Villa yêu cầu lưu trú tối thiểu 3 đêm');
  });

  it('translates the code for English guests and carries the number over', () => {
    expect(apiErrorMessage(minStay, 'en', en)).toBe('This villa requires a minimum stay of 3 nights.');
    const guests = new ApiError(422, 'GUEST_LIMIT_EXCEEDED', 'Số khách vượt quá sức chứa của phòng (tối đa 6)');
    expect(apiErrorMessage(guests, 'en', en)).toBe('Too many guests for this villa (maximum 6).');
  });

  it('never shows Vietnamese text to an English guest', () => {
    const unknownCode = new ApiError(400, 'SOMETHING_NEW', 'Lỗi chưa được dịch');
    expect(apiErrorMessage(unknownCode, 'en', en)).toBe(en('errors.somethingWentWrong'));
    const numberMissing = new ApiError(422, 'MIN_STAY_NOT_MET', 'Villa yêu cầu lưu trú dài hơn');
    expect(apiErrorMessage(numberMissing, 'en', en)).toBe(en('errors.somethingWentWrong'));
  });

  it('translates English global-handler errors for Vietnamese guests', () => {
    const validation = new ApiError(400, 'VALIDATION_FAILED', 'Validation failed');
    expect(apiErrorMessage(validation, 'vi', vi)).toBe(vi('errors.api.validation'));
    const rateLimited = new ApiError(429, 'RATE_LIMIT_EXCEEDED', 'Too many requests');
    expect(apiErrorMessage(rateLimited, 'vi', vi)).toBe(vi('errors.api.rateLimited'));
    expect(apiErrorMessage(rateLimited, 'en', en)).toBe(en('errors.api.rateLimited'));
  });

  it('falls back to the generic message for unknown or generic failures', () => {
    const internal = new ApiError(500, 'INTERNAL_ERROR', 'An unexpected error occurred');
    expect(apiErrorMessage(internal, 'en', en)).toBe(en('errors.somethingWentWrong'));
    expect(apiErrorMessage(internal, 'vi', vi)).toBe(vi('errors.somethingWentWrong'));
    const bare = new ApiError(418, 'HTTP_418', 'Request failed (418)');
    expect(apiErrorMessage(bare, 'en', en)).toBe(en('errors.somethingWentWrong'));
  });

  it('keeps a specific English server message for English guests when the code is unknown', () => {
    const specific = new ApiError(400, 'NEW_RULE', 'Pets are not allowed in this villa');
    expect(apiErrorMessage(specific, 'en', en)).toBe('Pets are not allowed in this villa');
    expect(apiErrorMessage(specific, 'vi', vi)).toBe(vi('errors.somethingWentWrong'));
  });

  it('explains network failures and hides internal errors', () => {
    expect(apiErrorMessage(new TypeError('Failed to fetch'), 'vi', vi)).toBe(vi('errors.api.network'));
    expect(apiErrorMessage(new TypeError('NetworkError when attempting to fetch resource.'), 'en', en)).toBe(
      en('errors.api.network'),
    );
    expect(apiErrorMessage(new Error('Checkout URL not received'), 'en', en)).toBe(en('errors.somethingWentWrong'));
    expect(apiErrorMessage(null, 'vi', vi)).toBe(vi('errors.somethingWentWrong'));
  });

  it('maps every code to a key that exists in both languages', () => {
    for (const key of Object.values(API_ERROR_KEYS)) {
      expect(vi(key), key).not.toBe(key);
      expect(en(key), key).not.toBe(key);
    }
  });

  it('uses the screen fallback instead of the generic message', () => {
    const fallback = vi('account.bookingActions.cancelFailed');
    const internal = new ApiError(500, 'INTERNAL_ERROR', 'An unexpected error occurred');
    expect(apiErrorMessage(internal, 'vi', vi, fallback)).toBe(fallback);
    expect(apiErrorMessage(new Error('boom'), 'vi', vi, fallback)).toBe(fallback);
    // A known code or a network failure is still more specific than the fallback.
    const cancelled = new ApiError(409, 'ALREADY_CANCELLED', 'Đơn đặt phòng đã được hủy trước đó');
    expect(apiErrorMessage(cancelled, 'en', en, en('account.bookingActions.cancelFailed'))).toBe(
      'This booking was already cancelled.',
    );
    expect(apiErrorMessage(new TypeError('Failed to fetch'), 'vi', vi, fallback)).toBe(vi('errors.api.network'));
  });
});

describe('apiErrorMessage on sign-in pages', () => {
  it('never shows the Vietnamese sign-in error to an English guest', () => {
    const wrong = new ApiError(401, 'INVALID_CREDENTIALS', 'Sai tên đăng nhập hoặc mật khẩu');
    expect(apiErrorMessage(wrong, 'vi', vi)).toBe('Sai tên đăng nhập hoặc mật khẩu');
    expect(apiErrorMessage(wrong, 'en', en)).toBe('The username or password is incorrect.');
  });

  it('keeps the lock-out minutes and the username length', () => {
    const locked = new ApiError(429, 'LOCKED', 'Tài khoản bị khóa tạm thời do nhập sai quá nhiều lần. Thử lại sau 15 phút.');
    expect(apiErrorMessage(locked, 'en', en)).toBe(
      'This account is temporarily locked after too many failed attempts. Please try again in 15 minutes.',
    );
    const shortName = new ApiError(422, 'INVALID_USERNAME', 'Tên đăng nhập phải có ít nhất 3 ký tự');
    expect(apiErrorMessage(shortName, 'en', en)).toBe('The username must be at least 3 characters.');
  });

  it('translates sign-up and link errors for English guests', () => {
    const taken = new ApiError(422, 'USERNAME_TAKEN', 'Tên đăng nhập đã tồn tại');
    expect(apiErrorMessage(taken, 'en', en)).toBe('This username is already taken.');
    const closed = new ApiError(422, 'REGISTRATION_UNAVAILABLE', 'Đăng ký tạm thời không khả dụng: hệ thống chưa cấu hình email xác minh tài khoản');
    expect(apiErrorMessage(closed, 'en', en)).toBe(en('errors.api.registrationUnavailable'));
    const badLink = new ApiError(400, 'INVALID_TOKEN', 'Link xác thực không hợp lệ hoặc đã hết hạn');
    expect(apiErrorMessage(badLink, 'en', en)).toBe('This link is invalid or has expired.');
    const expired = new ApiError(422, 'EXPIRED_TOKEN', 'Token đã hết hạn');
    expect(apiErrorMessage(expired, 'en', en)).toBe('This link has expired. Please request a new one.');
  });
});

describe('apiErrorMessage on account pages', () => {
  it('translates profile errors whose server text has no diacritics', () => {
    // ProfileService writes "Email da duoc su dung" without accents; we show our own sentence.
    const taken = new ApiError(422, 'EMAIL_TAKEN', 'Email da duoc su dung');
    expect(apiErrorMessage(taken, 'vi', vi)).toBe('Email này đã được một tài khoản khác sử dụng.');
    expect(apiErrorMessage(taken, 'en', en)).toBe('This email is already used by another account.');
    const invalid = new ApiError(422, 'INVALID_EMAIL', 'Email khong hop le');
    expect(apiErrorMessage(invalid, 'vi', vi)).toBe(vi('errors.api.emailInvalid'));
  });

  it('carries the minimum password length into the English message', () => {
    const weak = new ApiError(422, 'WEAK_PASSWORD', 'Mật khẩu mới phải có ít nhất 8 ký tự');
    expect(apiErrorMessage(weak, 'vi', vi)).toBe('Mật khẩu mới phải có ít nhất 8 ký tự');
    expect(apiErrorMessage(weak, 'en', en)).toBe('The password must be at least 8 characters.');
  });

  it('translates password-change errors both ways', () => {
    const wrong = new ApiError(422, 'INVALID_CURRENT_PASSWORD', 'Mật khẩu hiện tại không đúng');
    expect(apiErrorMessage(wrong, 'en', en)).toBe('Your current password is incorrect.');
    // ProfileApi answers this one in English.
    const mismatch = new ApiError(400, 'PASSWORD_MISMATCH', 'Password confirmation does not match');
    expect(apiErrorMessage(mismatch, 'vi', vi)).toBe('Mật khẩu mới và xác nhận không khớp.');
  });

  it('turns English upload and preference errors into Vietnamese', () => {
    const storage = new ApiError(500, 'FILE_STORAGE_ERROR', 'Only JPEG, PNG, GIF, WebP and AVIF images are allowed');
    expect(apiErrorMessage(storage, 'vi', vi)).toBe(vi('errors.api.avatarInvalid'));
    const tooLarge = new ApiError(413, 'FILE_TOO_LARGE', 'File exceeds the maximum upload size');
    expect(apiErrorMessage(tooLarge, 'vi', vi)).toBe(vi('errors.api.fileTooLarge'));
    const prefs = new ApiError(422, 'INVALID_PREFERENCES', 'Invalid currency preference');
    expect(apiErrorMessage(prefs, 'vi', vi)).toBe(vi('errors.api.validation'));
  });
});
