'use client';

import { useSettings, type Currency } from '../settings/SettingsContext';
import { translations } from './translations';
import { dateLocale, formatDate, formatDateTime, formatMoney } from './format';

type Translations = typeof translations.en;
type NestedKeyOf<ObjectType extends object> = {
  [Key in keyof ObjectType & (string | number)]: ObjectType[Key] extends object
    ? `${Key}.${NestedKeyOf<ObjectType[Key]>}`
    : `${Key}`;
}[keyof ObjectType & (string | number)];

export type TranslationKey = NestedKeyOf<Translations>;

export function useTranslation() {
  const { settings } = useSettings();
  const lang = settings.lang;
  const t = (key: TranslationKey): string => {
    const keys = key.split('.');
    let current: any = translations[lang];
    for (const k of keys) {
      if (current[k] === undefined) {
        // Fallback to English
        let fallback: any = translations.en;
        for (const fk of keys) {
          if (fallback[fk] === undefined) return key;
          fallback = fallback[fk];
        }
        return fallback;
      }
      current = current[k];
    }
    return current;
  };
  /** Translates a key built at runtime (e.g. from an API status), or returns `fallback` when it is unknown. */
  const tOr = (key: string, fallback: string): string => {
    const value = t(key as TranslationKey);
    return value === key ? fallback : value;
  };
  return { t, tOr, lang };
}

/**
 * Money in the guest's chosen display currency. Amounts are VND unless the caller
 * states otherwise — pass 'USD' only for hard-coded marketing figures quoted in dollars.
 */
export function useCurrency() {
  const { settings } = useSettings();

  const formatCurrency = (value: number | string | null | undefined, source: Currency = 'VND'): string =>
    formatMoney(value, settings.currency, source);

  return { formatCurrency, currency: settings.currency };
}

/** Dates in the guest's language (vi-VN / en-GB). */
export function useDateFormat() {
  const { settings } = useSettings();
  const lang = settings.lang;
  return {
    locale: dateLocale(lang),
    formatDate: (value: unknown, options?: Intl.DateTimeFormatOptions) => formatDate(value, lang, options),
    formatDateTime: (value: unknown) => formatDateTime(value, lang),
  };
}
