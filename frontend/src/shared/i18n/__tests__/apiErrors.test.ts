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
});
