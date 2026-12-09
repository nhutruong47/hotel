import { apiErrorMessage, serverText } from '../../shared/i18n/apiErrors';
import { interpolate } from '../../shared/i18n/format';
import type { TranslationKey } from '../../shared/i18n/hooks';
import type { Lang } from '../../shared/settings/SettingsContext';

/**
 * Field limits of `ContactRequest` (backend `contact/dto/ContactRequest.java`), so the form
 * stops long input itself instead of sending it and getting a bare "validation failed".
 */
export const CONTACT_LIMITS = { name: 255, email: 255, phone: 64, subject: 255, message: 5000 } as const;

export interface ContactFields {
  name: string;
  email: string;
  subject: string;
  message: string;
}

/**
 * What went wrong with a contact request: a check the page made itself, or the failed
 * request. Kept raw and worded on render, so switching VI/EN re-words it.
 */
export type ContactProblem = { key: TranslationKey } | { error: unknown };

/** The server's answer to a sent request, kept raw for the same reason. */
export interface ContactReceipt {
  message: string;
  ticketId: string;
}

type Translate = (key: TranslationKey) => string;

/**
 * The check the page makes before sending. The server rejects a blank (whitespace-only)
 * subject too, so it is checked here rather than surfacing as a generic validation error.
 */
export function contactFormProblem(fields: ContactFields): ContactProblem | null {
  const incomplete =
    fields.name.trim().length < 2 ||
    !fields.email.includes('@') ||
    fields.subject.trim().length === 0 ||
    fields.message.trim().length < 5;
  return incomplete ? { key: 'content.contact.fillRequired' } : null;
}

export function contactProblemText(problem: ContactProblem, lang: Lang, t: Translate): string {
  if ('key' in problem) return t(problem.key);
  return apiErrorMessage(problem.error, lang, t, t('content.contact.sendFailed'));
}

/**
 * The confirmation lines. The server confirms in Vietnamese, so English guests get our
 * own sentence. The ticket line is left out when the server sent no ticket number: we do
 * not show a made-up one, because guests quote it to the concierge.
 */
export function contactReceiptText(
  receipt: ContactReceipt,
  lang: Lang,
  t: Translate,
): { message: string; ticket: string | null } {
  const ticketId = receipt.ticketId.trim();
  return {
    message: serverText(receipt.message, lang, t('content.contact.sent')),
    ticket: ticketId ? interpolate(t('content.contact.ticket'), { id: ticketId }) : null,
  };
}
