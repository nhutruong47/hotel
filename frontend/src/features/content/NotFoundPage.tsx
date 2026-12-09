'use client';

import Link from 'next/link';
import { useTranslation } from '../../shared/i18n/hooks';

export const NotFoundPage = () => {
  const { t } = useTranslation();
  return (
    <section className="min-h-screen bg-brand-sand px-5 pb-24 pt-32 sm:px-8 lg:px-12 lg:pt-40">
      <div className="mx-auto max-w-[1180px]">
        <p className="mb-5 text-xs font-semibold uppercase tracking-[0.22em] text-brand-sage">{t('notFound.eyebrow')}</p>
        <h1 className="max-w-[12ch] text-5xl leading-[1.04] text-brand-charcoal sm:text-7xl">{t('notFound.title')}</h1>
        <p className="mt-6 max-w-2xl text-base leading-8 text-brand-ink/64">{t('notFound.description')}</p>
        <div className="mt-12">
          <div className="flex flex-wrap justify-center gap-3 rounded-[2rem] bg-brand-paper p-8 text-center">
            <Link
              href="/"
              className="inline-flex rounded-full bg-brand-forest px-6 py-4 text-xs font-semibold uppercase tracking-[0.14em] text-brand-white"
            >
              {t('notFound.home')}
            </Link>
            <Link
              href="/villas"
              className="inline-flex rounded-full border border-brand-stone px-6 py-4 text-xs font-semibold uppercase tracking-[0.14em] text-brand-ink"
            >
              {t('notFound.villas')}
            </Link>
          </div>
        </div>
      </div>
    </section>
  );
};
