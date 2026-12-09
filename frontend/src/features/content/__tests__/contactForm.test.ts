import { describe, expect, it } from 'vitest';
import { ApiError } from '../../../shared/api/client';
import type { TranslationKey } from '../../../shared/i18n/hooks';
import { translations } from '../../../shared/i18n/translations';
import { contactFormProblem, contactProblemText, contactReceiptText } from '../contactForm';

function translator(lang: 'vi' | 'en') {
  return (key: TranslationKey): string =>
    key.split('.').reduce<any>((node, part) => node?.[part], translations[lang]) ?? key;
}
const vi = translator('vi');
const en = translator('en');

/** The confirmation ContactApi sends today. */
const SERVER_RECEIPT = {
  message: 'Tin nhắn của bạn đã được gửi thành công. Chúng tôi sẽ liên hệ lại sớm nhất có thể.',
  ticketId: 'TKT-000042',
};

const filled = { name: 'Lan Anh', email: 'lan@example.com', subject: 'Airport pickup', message: 'Flight VN123 at 9am' };

describe('contactFormProblem', () => {
  it('accepts a complete request', () => {
    expect(contactFormProblem(filled)).toBeNull();
  });

  it.each([
    ['a one-letter name', { ...filled, name: ' A ' }],
    ['an email without @', { ...filled, email: 'lan.example.com' }],
    ['a blank subject the server would reject', { ...filled, subject: '   ' }],
    ['a too-short message', { ...filled, message: ' hi ' }],
  ])('stops %s before sending', (_label, fields) => {
    expect(contactFormProblem(fields)).toEqual({ key: 'content.contact.fillRequired' });
  });
});

describe('contactReceiptText', () => {
  it('keeps the server confirmation for Vietnamese guests', () => {
    expect(contactReceiptText(SERVER_RECEIPT, 'vi', vi)).toEqual({
      message: SERVER_RECEIPT.message,
      ticket: 'Mã phiếu: TKT-000042',
    });
  });

  it('gives English guests an English confirmation and ticket label', () => {
    const text = contactReceiptText(SERVER_RECEIPT, 'en', en);
    expect(text).toEqual({
      message: en('content.contact.sent'),
      ticket: 'Ticket number: TKT-000042',
    });
    expect(`${text.message} ${text.ticket}`).not.toMatch(/Mã phiếu|Tin nhắn/);
  });

  it('re-words the same receipt when the guest switches language', () => {
    expect(contactReceiptText(SERVER_RECEIPT, 'vi', vi).ticket).toBe('Mã phiếu: TKT-000042');
    expect(contactReceiptText(SERVER_RECEIPT, 'en', en).ticket).toBe('Ticket number: TKT-000042');
  });

  it('uses our own sentence when the server sends none', () => {
    expect(contactReceiptText({ message: '', ticketId: 'TKT-000007' }, 'vi', vi).message).toBe(
      vi('content.contact.sent'),
    );
  });

  it('shows no ticket line rather than a made-up ticket number', () => {
    expect(contactReceiptText({ message: SERVER_RECEIPT.message, ticketId: '  ' }, 'vi', vi).ticket).toBeNull();
  });
});

describe('contactProblemText', () => {
  it('words a check made by the page in the current language', () => {
    const problem = { key: 'content.contact.fillRequired' } as const;
    expect(contactProblemText(problem, 'vi', vi)).toBe(vi('content.contact.fillRequired'));
    expect(contactProblemText(problem, 'en', en)).toBe(en('content.contact.fillRequired'));
  });

  it('explains a rate limit instead of a generic failure', () => {
    const problem = { error: new ApiError(429, 'RATE_LIMIT_EXCEEDED', 'Too many requests') };
    expect(contactProblemText(problem, 'en', en)).toBe(en('errors.api.rateLimited'));
    expect(contactProblemText(problem, 'vi', vi)).toBe(vi('errors.api.rateLimited'));
  });

  it('explains a field the server rejected', () => {
    const problem = { error: new ApiError(400, 'VALIDATION_ERROR', 'Validation failed') };
    expect(contactProblemText(problem, 'vi', vi)).toBe(vi('errors.api.validation'));
  });

  it('says the server could not be reached when offline', () => {
    const problem = { error: new TypeError('Failed to fetch') };
    expect(contactProblemText(problem, 'en', en)).toBe(en('errors.api.network'));
  });

  it('falls back to the concierge hotline hint for anything else', () => {
    const problem = { error: new ApiError(500, 'INTERNAL_ERROR', 'An unexpected error occurred') };
    expect(contactProblemText(problem, 'vi', vi)).toBe(vi('content.contact.sendFailed'));
    expect(contactProblemText(problem, 'en', en)).toBe(en('content.contact.sendFailed'));
  });
});
