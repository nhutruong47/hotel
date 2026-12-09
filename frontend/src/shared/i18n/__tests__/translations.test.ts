import { describe, expect, it } from 'vitest';
import { translations } from '../translations';

function leafKeys(node: unknown, prefix = ''): string[] {
  if (node === null || typeof node !== 'object') return [prefix];
  return Object.entries(node as Record<string, unknown>).flatMap(([k, v]) => leafKeys(v, prefix ? `${prefix}.${k}` : k));
}

function leaves(node: unknown, prefix = ''): Array<[string, unknown]> {
  if (node === null || typeof node !== 'object') return [[prefix, node]];
  return Object.entries(node as Record<string, unknown>).flatMap(([k, v]) => leaves(v, prefix ? `${prefix}.${k}` : k));
}

const SYNCED = ['account', 'calendar', 'notFound', 'bookings.status', 'home', 'nav', 'footer', 'villas', 'booking', 'errors'] as const;

function pick(lang: 'vi' | 'en', path: string): unknown {
  return path.split('.').reduce<any>((node, key) => node?.[key], translations[lang]);
}

describe('translations', () => {
  it.each(SYNCED)('%s has the same keys in Vietnamese and English', (path) => {
    expect(leafKeys(pick('vi', path)).sort()).toEqual(leafKeys(pick('en', path)).sort());
  });

  it('names every booking status the API can return', () => {
    const statuses = ['PENDING_PAYMENT', 'PAID', 'CHECKED_IN', 'CHECKED_OUT', 'COMPLETED', 'CANCELLED', 'EXPIRED', 'NO_SHOW'];
    for (const lang of ['vi', 'en'] as const) {
      expect(Object.keys(translations[lang].bookings.status).sort()).toEqual([...statuses].sort());
    }
  });

  it('has no empty strings in the synced namespaces', () => {
    for (const lang of ['vi', 'en'] as const) {
      for (const path of SYNCED) {
        for (const [key, value] of leaves(pick(lang, path), path)) {
          expect(typeof value === 'string' && value.trim().length > 0, `${lang}.${key}`).toBe(true);
        }
      }
    }
  });

  it('keeps the same placeholders in both languages', () => {
    const placeholders = (s: unknown) => (String(s).match(/\{\w+\}/g) ?? []).sort();
    for (const path of SYNCED) {
      for (const [key, value] of leaves(pick('en', path), path)) {
        expect(placeholders(pick('vi', key)), key).toEqual(placeholders(value));
      }
    }
  });
});
