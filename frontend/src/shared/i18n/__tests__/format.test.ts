import { describe, expect, it } from 'vitest';
import {
  VND_PER_USD,
  convertMoney,
  formatDate,
  formatDateTime,
  formatMoney,
  interpolate,
  parseDate,
  toIsoDate,
} from '../format';

// Intl uses NBSP / narrow NBSP between amount and symbol; compare on plain spaces.
const plain = (s: string) => s.replace(/[  ]/g, ' ');

describe('formatMoney', () => {
  it('shows a VND booking total in VND without conversion', () => {
    expect(plain(formatMoney(4_500_000, 'VND'))).toBe('4.500.000 ₫');
  });

  it('converts a VND booking total to USD instead of printing it as dollars', () => {
    // The old success page printed 4,500,000 VND as "$4,500,000".
    expect(formatMoney(4_500_000, 'USD')).toBe('$180');
    expect(formatMoney('11250000', 'USD')).toBe('$450');
  });

  it('keeps small VND amounts (vouchers, fees) in VND — no "< 100,000 means USD" guess', () => {
    expect(plain(formatMoney(50_000, 'VND'))).toBe('50.000 ₫');
    expect(formatMoney(50_000, 'USD')).toBe('$2');
    expect(formatMoney(12_345, 'USD')).toBe('$0.49');
  });

  it('converts USD marketing figures when the guest displays VND', () => {
    expect(plain(formatMoney(450, 'VND', 'USD'))).toBe('11.250.000 ₫');
    expect(formatMoney(1150, 'USD', 'USD')).toBe('$1,150');
    expect(formatMoney(95.5, 'USD', 'USD')).toBe('$95.50');
  });

  it('returns a dash for missing or non-numeric values', () => {
    expect(formatMoney(undefined, 'VND')).toBe('—');
    expect(formatMoney(null, 'USD')).toBe('—');
    expect(formatMoney('', 'USD')).toBe('—');
    expect(formatMoney('abc', 'VND')).toBe('—');
  });

  it('round-trips through the display rate', () => {
    expect(convertMoney(VND_PER_USD, 'VND', 'USD')).toBe(1);
    expect(convertMoney(1, 'USD', 'VND')).toBe(VND_PER_USD);
    expect(convertMoney(123, 'VND', 'VND')).toBe(123);
  });
});

describe('dates', () => {
  it('reads yyyy-MM-dd as the local calendar day', () => {
    const d = parseDate('2026-12-20')!;
    expect([d.getFullYear(), d.getMonth(), d.getDate(), d.getHours()]).toEqual([2026, 11, 20, 0]);
  });

  it('writes the local calendar day back (no UTC shift)', () => {
    expect(toIsoDate(new Date(2026, 11, 20))).toBe('2026-12-20');
    expect(toIsoDate(new Date(2026, 0, 5, 23, 59))).toBe('2026-01-05');
    expect(toIsoDate(parseDate('2026-03-09')!)).toBe('2026-03-09');
  });

  it('formats in the guest language', () => {
    expect(formatDate('2026-12-20', 'en')).toBe('20 Dec 2026');
    expect(formatDate('2026-12-20', 'vi')).toMatch(/20.*12.*2026/);
    expect(formatDate('2026-12-20', 'en', { month: 'long', year: 'numeric' })).toBe('December 2026');
    expect(formatDateTime('2026-12-20T09:05:00', 'en')).toMatch(/20 Dec 2026.*09:05/);
  });

  it('falls back safely on bad input', () => {
    expect(formatDate(undefined, 'vi')).toBe('—');
    expect(formatDate('not-a-date', 'en')).toBe('not-a-date');
    expect(parseDate('')).toBeNull();
  });
});

describe('interpolate', () => {
  it('fills known placeholders and leaves unknown ones', () => {
    expect(interpolate('Booking #{id} · {status}', { id: 42 })).toBe('Booking #42 · {status}');
    expect(interpolate('{n} đêm', { n: 3 })).toBe('3 đêm');
  });
});
