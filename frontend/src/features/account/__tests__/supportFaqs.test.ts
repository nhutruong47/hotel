import { describe, expect, it } from 'vitest';
import { filterFaqs, SUPPORT_FAQS } from '../supportFaqs';

describe('support FAQs', () => {
  it('has the same categories and question count in both languages', () => {
    const shape = (lang: 'vi' | 'en') => SUPPORT_FAQS[lang].map((c) => `${c.id}:${c.items.length}`);
    expect(shape('vi')).toEqual(shape('en'));
  });

  it('states the refund tiers the backend applies (3+ days 100%, 1–2 days 50%)', () => {
    const policy = (lang: 'vi' | 'en') =>
      SUPPORT_FAQS[lang].find((c) => c.id === 'cancellation')!.items[0].a;
    for (const lang of ['vi', 'en'] as const) {
      expect(policy(lang)).toContain('3');
      expect(policy(lang)).toContain('100%');
      expect(policy(lang)).toContain('1–2');
      expect(policy(lang)).toContain('50%');
      // The old copy promised 7-day tiers that the system never applied.
      expect(policy(lang)).not.toMatch(/7\+|72/);
    }
  });

  it('uses the same check-in / check-out hours as the villa pages (14:00 / 11:00)', () => {
    for (const lang of ['vi', 'en'] as const) {
      const answer = SUPPORT_FAQS[lang].find((c) => c.id === 'stay')!.items[0].a;
      expect(answer).toContain('14:00');
      expect(answer).toContain('11:00');
    }
  });

  it('filters by question or answer, case-insensitively, and drops empty categories', () => {
    const en = filterFaqs(SUPPORT_FAQS.en, 'AIRPORT');
    expect(en).toHaveLength(1);
    expect(en[0].id).toBe('stay');
    expect(en[0].items).toHaveLength(1);

    const vi = filterFaqs(SUPPORT_FAQS.vi, 'sân bay');
    expect(vi.map((c) => c.id)).toEqual(['stay']);

    expect(filterFaqs(SUPPORT_FAQS.en, '   ')).toBe(SUPPORT_FAQS.en);
    expect(filterFaqs(SUPPORT_FAQS.en, 'zzz-no-match')).toEqual([]);
  });
});
