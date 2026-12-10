'use client';

import { useState } from 'react';
import { useMutation } from '@tanstack/react-query';
import { api, API_PATHS, ApiError } from '../../shared/api/client';
import { useTranslation } from '../../shared/i18n/hooks';
import { filterFaqs, SUPPORT_FAQS } from './supportFaqs';

export function SupportPage() {
  const [openFaq, setOpenFaq] = useState<string | null>(null);
  const [searchQuery, setSearchQuery] = useState('');
  const [formState, setFormState] = useState({ subject: '', category: '', message: '', name: '', email: '' });
  const [submitMsg, setSubmitMsg] = useState<string | null>(null);
  const [submitOk, setSubmitOk] = useState(false);
  const { t, lang } = useTranslation();

  const filteredFAQS = filterFaqs(SUPPORT_FAQS[lang], searchQuery);

  const submitMutation = useMutation<{ message: string }, ApiError, typeof formState>({
    mutationFn: (body) => api.post<{ message: string }>(API_PATHS.contact, body),
    onSuccess: () => {
      setSubmitOk(true);
      setSubmitMsg(t('account.support.sent'));
      setFormState({ subject: '', category: '', message: '', name: '', email: '' });
    },
    onError: () => {
      setSubmitOk(false);
      setSubmitMsg(t('account.support.failed'));
    },
  });

  function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (!formState.message.trim() || !formState.name.trim() || !formState.email.trim()) {
      setSubmitOk(false);
      setSubmitMsg(t('account.support.required'));
      return;
    }
    submitMutation.mutate(formState);
  }

  const inputCls = 'mt-2 h-12 w-full rounded-full border border-brand-stone bg-brand-white px-5 text-sm text-brand-charcoal placeholder:text-brand-ink/40 focus:border-brand-forest focus:outline-none focus:ring-1 focus:ring-brand-forest transition-colors';

  return (
    <div>
      <div className="mb-7">
        <p className="text-xs font-semibold uppercase tracking-[0.22em] text-brand-sage">{t('account.eyebrow')}</p>
        <h1 className="mt-2 text-4xl text-brand-charcoal sm:text-5xl">{t('account.support.title')}</h1>
      </div>

      <div className="grid gap-6 lg:grid-cols-[1.4fr_1fr]">
        {/* ── Left: FAQ + Contact Form ── */}
        <div className="space-y-6">
          {/* FAQ */}
          <div className="rounded-2xl bg-brand-paper p-6 shadow-[0_4px_24px_rgba(32,52,43,0.07)] sm:p-8">
            <h2 className="text-xl font-semibold text-brand-charcoal">{t('account.support.faqTitle')}</h2>
            
            <div className="mt-4">
              <input 
                type="text" 
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                placeholder={t('account.support.search')}
                className="h-10 w-full rounded-full border border-brand-stone bg-brand-white px-5 text-sm text-brand-charcoal placeholder:text-brand-ink/40 focus:border-brand-forest focus:outline-none focus:ring-1 focus:ring-brand-forest transition-colors"
              />
            </div>

            <div className="mt-6 space-y-6">
              {filteredFAQS.length === 0 && (
                <p className="text-sm text-brand-ink/60">{t('account.support.noResults')}</p>
              )}
              {filteredFAQS.map((cat) => (
                <div key={cat.id}>
                  <p className="mb-3 text-[0.65rem] font-semibold uppercase tracking-[0.2em] text-brand-sage">{cat.category}</p>
                  <div className="space-y-2">
                    {cat.items.map((item) => {
                      const id = `${cat.id}-${item.q}`;
                      const isOpen = openFaq === id;
                      return (
                        <div key={id} className="overflow-hidden rounded-xl border border-brand-ink/6">
                          <button
                            type="button"
                            onClick={() => setOpenFaq(isOpen ? null : id)}
                            className="flex w-full items-center justify-between gap-3 px-5 py-4 text-left text-sm font-semibold text-brand-charcoal transition hover:bg-brand-ink/3"
                          >
                            {item.q}
                            <svg
                              xmlns="http://www.w3.org/2000/svg" width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"
                              className={`shrink-0 text-brand-ink/40 transition-transform ${isOpen ? 'rotate-180' : ''}`}
                            >
                              <path d="m6 9 6 6 6-6"/>
                            </svg>
                          </button>
                          {isOpen && (
                            <p className="border-t border-brand-ink/6 px-5 py-4 text-sm leading-relaxed text-brand-ink/70">
                              {item.a}
                            </p>
                          )}
                        </div>
                      );
                    })}
                  </div>
                </div>
              ))}
            </div>
          </div>

          {/* Contact Form */}
          <div className="rounded-2xl bg-brand-paper p-6 shadow-[0_4px_24px_rgba(32,52,43,0.07)] sm:p-8">
            <h2 className="text-xl font-semibold text-brand-charcoal">{t('account.support.sendTitle')}</h2>
            <p className="mt-1 text-sm text-brand-ink/60">{t('account.support.sendDesc')}</p>

            <form className="mt-6 space-y-4" onSubmit={handleSubmit}>
              <div className="grid gap-4 sm:grid-cols-2">
                <label className="block">
                  <span className="text-sm font-semibold text-brand-charcoal">{t('account.support.name')}</span>
                  <input value={formState.name} onChange={(e) => setFormState({ ...formState, name: e.target.value })} required className={inputCls} placeholder={t('account.support.namePlaceholder')} />
                </label>
                <label className="block">
                  <span className="text-sm font-semibold text-brand-charcoal">{t('account.support.email')}</span>
                  <input type="email" value={formState.email} onChange={(e) => setFormState({ ...formState, email: e.target.value })} required className={inputCls} placeholder="your@email.com" />
                </label>
              </div>

              <label className="block">
                <span className="text-sm font-semibold text-brand-charcoal">{t('account.support.category')}</span>
                <select value={formState.category} onChange={(e) => setFormState({ ...formState, category: e.target.value })} className={inputCls}>
                  <option value="">{t('account.support.categoryPlaceholder')}</option>
                  <option value="booking">{t('account.support.catBooking')}</option>
                  <option value="cancellation">{t('account.support.catCancellation')}</option>
                  <option value="payment">{t('account.support.catPayment')}</option>
                  <option value="checkin">{t('account.support.catCheckin')}</option>
                  <option value="general">{t('account.support.catGeneral')}</option>
                </select>
              </label>

              <label className="block">
                <span className="text-sm font-semibold text-brand-charcoal">{t('account.support.subject')}</span>
                <input value={formState.subject} onChange={(e) => setFormState({ ...formState, subject: e.target.value })} className={inputCls} placeholder={t('account.support.subjectPlaceholder')} />
              </label>

              <label className="block">
                <span className="text-sm font-semibold text-brand-charcoal">{t('account.support.message')}</span>
                <textarea
                  value={formState.message}
                  onChange={(e) => setFormState({ ...formState, message: e.target.value })}
                  required
                  rows={5}
                  className="mt-2 w-full rounded-[1.25rem] border border-brand-stone bg-brand-white p-5 text-sm text-brand-charcoal placeholder:text-brand-ink/40 focus:border-brand-forest focus:outline-none focus:ring-1 focus:ring-brand-forest transition-colors"
                  placeholder={t('account.support.messagePlaceholder')}
                />
              </label>

              {submitMsg && (
                <p className={`rounded-[1rem] px-5 py-3.5 text-sm ${submitOk ? 'bg-brand-forest/10 text-brand-forest' : 'bg-red-50 text-red-700'}`}>
                  {submitMsg}
                </p>
              )}

              <button
                type="submit"
                disabled={submitMutation.isPending}
                className="rounded-full bg-brand-forest px-7 py-3 text-xs font-semibold uppercase tracking-[0.14em] text-brand-white transition hover:bg-brand-forest-deep disabled:opacity-50"
              >
                {submitMutation.isPending ? t('account.support.sending') : t('account.support.send')}
              </button>
            </form>
          </div>
        </div>

        {/* ── Right: Contact Info ── */}
        <div className="space-y-5">
          {/* Direct contact */}
          <div className="rounded-2xl bg-brand-paper p-6 shadow-[0_4px_24px_rgba(32,52,43,0.07)]">
            <h2 className="text-lg font-semibold text-brand-charcoal">{t('account.support.contactTitle')}</h2>
            <p className="mt-1 text-xs text-brand-ink/55">{t('account.support.contactHours')}</p>

            <div className="mt-5 space-y-4">
              {[
                {
                  label: t('account.support.phone'),
                  value: '+84 901 234 567',
                  href: 'tel:+84901234567',
                  icon: <svg xmlns="http://www.w3.org/2000/svg" width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><path d="M22 16.92v3a2 2 0 0 1-2.18 2 19.79 19.79 0 0 1-8.63-3.07A19.5 19.5 0 0 1 4.69 12 19.79 19.79 0 0 1 1.61 3.41 2 2 0 0 1 3.6 1.2h3a2 2 0 0 1 2 1.72c.127.96.361 1.903.7 2.81a2 2 0 0 1-.45 2.11L7.91 8.37a16 16 0 0 0 6.72 6.72l1.73-1.73a2 2 0 0 1 2.11-.45c.907.339 1.85.573 2.81.7A2 2 0 0 1 22 16.92z"/></svg>,
                },
                {
                  label: 'WhatsApp',
                  value: '+84 901 234 567',
                  href: 'https://wa.me/84901234567',
                  icon: <svg xmlns="http://www.w3.org/2000/svg" width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z"/></svg>,
                },
                {
                  label: 'Email',
                  value: 'hello@nhuvillas.com',
                  href: 'mailto:hello@nhuvillas.com',
                  icon: <svg xmlns="http://www.w3.org/2000/svg" width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><path d="M4 4h16c1.1 0 2 .9 2 2v12c0 1.1-.9 2-2 2H4c-1.1 0-2-.9-2-2V6c0-1.1.9-2 2-2z"/><polyline points="22,6 12,13 2,6"/></svg>,
                },
              ].map(({ label, value, href, icon }) => (
                <a
                  key={label}
                  href={href}
                  target={href.startsWith('http') ? '_blank' : undefined}
                  rel="noreferrer"
                  className="flex items-center gap-4 rounded-xl border border-brand-ink/6 px-5 py-4 transition hover:bg-brand-ink/3"
                >
                  <span className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-brand-forest/8 text-brand-forest">
                    {icon}
                  </span>
                  <div>
                    <p className="text-[0.65rem] font-semibold uppercase tracking-wider text-brand-ink/40">{label}</p>
                    <p className="text-sm font-medium text-brand-charcoal">{value}</p>
                  </div>
                </a>
              ))}
            </div>
          </div>

          {/* Quick links */}
          <div className="rounded-2xl bg-brand-paper p-6 shadow-[0_4px_24px_rgba(32,52,43,0.07)]">
            <h2 className="text-lg font-semibold text-brand-charcoal">{t('account.support.quickActions')}</h2>
            <div className="mt-4 space-y-2">
              {[
                { label: t('account.support.quickBookings'), href: '/account/bookings' },
                { label: t('account.support.quickProfile'),  href: '/account/profile' },
                { label: t('account.support.quickVillas'),   href: '/villas' },
              ].map(({ label, href }) => (
                <a
                  key={label}
                  href={href}
                  className="flex items-center justify-between rounded-xl border border-brand-ink/6 px-5 py-3.5 text-sm font-medium text-brand-ink transition hover:bg-brand-ink/3"
                >
                  {label}
                  <svg xmlns="http://www.w3.org/2000/svg" width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" className="text-brand-ink/30"><path d="M5 12h14"/><path d="m12 5 7 7-7 7"/></svg>
                </a>
              ))}
            </div>
          </div>

          {/* Future live chat placeholder */}
          <div className="rounded-2xl border border-dashed border-brand-sage/40 bg-brand-sage/5 p-6 text-center">
            <div className="mx-auto flex h-12 w-12 items-center justify-center rounded-xl bg-brand-sage/15 text-brand-sage">
              <svg xmlns="http://www.w3.org/2000/svg" width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
                <path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z"/>
              </svg>
            </div>
            <p className="mt-3 text-sm font-semibold text-brand-charcoal">{t('account.support.chatSoon')}</p>
            <p className="mt-1 text-xs text-brand-ink/50">{t('account.support.chatSoonDesc')}</p>
          </div>
        </div>
      </div>
    </div>
  );
}
