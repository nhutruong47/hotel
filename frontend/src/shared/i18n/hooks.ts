'use client';

import { useQuery } from '@tanstack/react-query';
import { useSettings } from '../settings/SettingsContext';
import { integrationsApi } from '../api/integrations';
import { translations } from './translations';

type Translations = typeof translations.en;
type NestedKeyOf<ObjectType extends object> = {
  [Key in keyof ObjectType & (string | number)]: ObjectType[Key] extends object
    ? `${Key}.${NestedKeyOf<ObjectType[Key]>}`
    : `${Key}`;
}[keyof ObjectType & (string | number)];

export function useTranslation() {
  const { settings } = useSettings();
  const lang = settings.lang;
  const t = (key: NestedKeyOf<Translations>): string => {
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
  return { t, lang };
}

export function useCurrency() {
  const { settings } = useSettings();
  const { data: fx } = useQuery({
    queryKey: ['currency', 'rates'],
    queryFn: () => integrationsApi.getCurrencyRates(),
    staleTime: 60 * 60 * 1000,
    retry: false,
  });

  // Live VND per 1 USD derived from /api/v1/currency/rates (base VND), falling back to 25,000
  const usdPerVnd = fx?.rates?.USD;
  const vndPerUsd = usdPerVnd && usdPerVnd > 0 ? Math.round(1 / usdPerVnd) : 25000;

  const formatCurrency = (value: number | string | undefined): string => {
    if (value == null) return '—';
    const num = typeof value === 'string' ? Number(value) : value;
    if (!Number.isFinite(num)) return '—';

    // Prices in the database/catalog are stored in USD (e.g. 450 = $450/night),
    // while VND amounts are >= 100,000. Normalize automatically using live FX rate:
    const isUsdBase = Math.abs(num) < 100000;

    if (settings.currency === 'USD') {
      const usdValue = isUsdBase ? num : num / vndPerUsd;
      return new Intl.NumberFormat('en-US', {
        style: 'currency',
        currency: 'USD',
        maximumFractionDigits: usdValue % 1 === 0 ? 0 : 2,
      }).format(usdValue);
    }

    const vndValue = isUsdBase ? Math.round(num * vndPerUsd) : num;
    return new Intl.NumberFormat('vi-VN', {
      style: 'currency',
      currency: 'VND',
      maximumFractionDigits: 0,
    }).format(vndValue);
  };

  return { formatCurrency, currency: settings.currency, vndPerUsd, fxSource: fx?.source ?? 'fallback' };
}
