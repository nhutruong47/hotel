import type { Currency, Lang } from '../settings/SettingsContext';

/**
 * Display-only conversion rate. Every amount the backend returns (prices, totals,
 * refunds, vouchers) is VND (ADR-0009 Q6); USD is only a presentation choice.
 */
export const VND_PER_USD = 25_000;

const DATE_ONLY = /^(\d{4})-(\d{2})-(\d{2})$/;

export function toAmount(value: unknown): number | null {
  if (value == null || value === '') return null;
  const num = typeof value === 'number' ? value : Number(value);
  return Number.isFinite(num) ? num : null;
}

export function convertMoney(amount: number, from: Currency, to: Currency): number {
  if (from === to) return amount;
  return from === 'VND' ? amount / VND_PER_USD : amount * VND_PER_USD;
}

/**
 * Formats an amount in the guest's display currency.
 * `source` is the currency the amount is stored in — VND for anything from the API;
 * only hard-coded marketing figures quoted in dollars pass 'USD'.
 */
export function formatMoney(value: unknown, display: Currency, source: Currency = 'VND'): string {
  const amount = toAmount(value);
  if (amount == null) return '—';
  const converted = convertMoney(amount, source, display);

  if (display === 'USD') {
    const cents = Math.round(converted * 100) / 100;
    const digits = Number.isInteger(cents) ? 0 : 2;
    return new Intl.NumberFormat('en-US', {
      style: 'currency',
      currency: 'USD',
      minimumFractionDigits: digits,
      maximumFractionDigits: digits,
    }).format(cents);
  }

  return new Intl.NumberFormat('vi-VN', {
    style: 'currency',
    currency: 'VND',
    minimumFractionDigits: 0,
    maximumFractionDigits: 0,
  }).format(Math.round(converted));
}

export function dateLocale(lang: Lang): string {
  return lang === 'vi' ? 'vi-VN' : 'en-GB';
}

/** Parses API dates; a bare `yyyy-MM-dd` is a calendar day, so it is read in local time (no UTC shift). */
export function parseDate(value: unknown): Date | null {
  if (value == null || value === '') return null;
  if (value instanceof Date) return Number.isNaN(value.getTime()) ? null : value;
  if (typeof value !== 'string' && typeof value !== 'number') return null;
  if (typeof value === 'string') {
    const m = DATE_ONLY.exec(value);
    if (m) return new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3]));
  }
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? null : date;
}

/** `yyyy-MM-dd` of the local calendar day (toISOString would shift to the previous day east of UTC). */
export function toIsoDate(date: Date): string {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, '0');
  const d = String(date.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

const DEFAULT_DATE: Intl.DateTimeFormatOptions = { day: 'numeric', month: 'short', year: 'numeric' };

export function formatDate(value: unknown, lang: Lang, options: Intl.DateTimeFormatOptions = DEFAULT_DATE): string {
  const date = parseDate(value);
  if (!date) return typeof value === 'string' && value ? value : '—';
  return date.toLocaleDateString(dateLocale(lang), options);
}

export function formatDateTime(value: unknown, lang: Lang): string {
  const date = parseDate(value);
  if (!date) return typeof value === 'string' && value ? value : '—';
  return date.toLocaleString(dateLocale(lang), {
    day: 'numeric',
    month: 'short',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  });
}

/** Fills `{name}` placeholders in a translated template. */
export function interpolate(template: string, vars: Record<string, string | number>): string {
  return template.replace(/\{(\w+)\}/g, (match, key: string) =>
    Object.prototype.hasOwnProperty.call(vars, key) ? String(vars[key]) : match,
  );
}
