'use client';

import { useEffect, useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import {
  integrationsApi,
  trackProductEvent,
  type DomesticMethod,
  type DomesticMethodCode,
  type VietQrPayload,
} from '../../shared/api/integrations';
import { useTranslation } from '../../shared/i18n/hooks';
import {
  DOMESTIC_METHODS_QUERY_KEY,
  DOMESTIC_METHOD_NAMES,
  domesticPaymentErrorKey,
  isTerminalPaymentError,
  safeGatewayUrl,
} from './domesticPayment';

/** The usable domestic methods; shared cache so the panel and its parents ask once. */
export function useDomesticMethods() {
  return useQuery<DomesticMethod[]>({
    queryKey: DOMESTIC_METHODS_QUERY_KEY,
    queryFn: integrationsApi.getDomesticMethods,
    staleTime: 5 * 60_000,
    retry: 1,
  });
}

type Props = {
  bookingId: number | string;
  /** Called when the backend says the booking can no longer be paid (hold expired, already paid…). */
  onUnpayable?: () => void;
};

/**
 * Domestic Vietnam payment for a PENDING_PAYMENT booking (ADR-0013): Dynamic VietQR
 * (reconciled by the SePay webhook), VNPay and MoMo (confirmed by their signed IPN).
 * Renders nothing when no method is available, so production without gateway keys
 * never shows a placeholder account or a link that would answer 503.
 */
export function DomesticPaymentPanel({ bookingId, onUnpayable }: Props) {
  const { t } = useTranslation();
  const methodsQuery = useDomesticMethods();
  const methods = methodsQuery.data ?? [];
  const [selected, setSelected] = useState<DomesticMethodCode | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [copied, setCopied] = useState<string | null>(null);

  const active = methods.find((m) => m.method === selected) ?? methods[0] ?? null;
  const method = active?.method ?? null;

  const vietQrQuery = useQuery<VietQrPayload>({
    queryKey: ['payments', 'vietqr', String(bookingId)],
    queryFn: () => integrationsApi.getVietQr(bookingId),
    enabled: method === 'VIETQR',
    retry: false,
    staleTime: 60_000,
  });

  const fail = (err: unknown) => {
    setError(err);
    if (isTerminalPaymentError(err)) onUnpayable?.();
  };

  useEffect(() => {
    if (isTerminalPaymentError(vietQrQuery.error)) onUnpayable?.();
    // onUnpayable is a parent callback; reacting to a new error is enough
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [vietQrQuery.error]);

  const redirect = (url: string | null | undefined, gateway: DomesticMethodCode) => {
    const target = safeGatewayUrl(url, window.location.origin);
    if (!target) {
      setError(new Error(t('booking.domestic.errNoLink')));
      return false;
    }
    trackProductEvent('checkout_redirect', { gateway, bookingId });
    window.location.assign(target);
    return true;
  };

  const vnPayMutation = useMutation({
    mutationFn: () => integrationsApi.createVnPayCheckout(bookingId),
    onSuccess: (res) => redirect(res.paymentUrl, 'VNPAY'),
    onError: fail,
  });

  const momoMutation = useMutation({
    mutationFn: () => integrationsApi.createMomoCheckout(bookingId),
    onSuccess: (res) => redirect(res.payUrl, 'MOMO'),
    onError: fail,
  });

  // Back from the gateway via the back/forward cache: the page is restored mid-redirect.
  const resetVnPay = vnPayMutation.reset;
  const resetMomo = momoMutation.reset;
  useEffect(() => {
    const onShow = (e: PageTransitionEvent) => {
      if (e.persisted) {
        resetVnPay();
        resetMomo();
      }
    };
    window.addEventListener('pageshow', onShow);
    return () => window.removeEventListener('pageshow', onShow);
  }, [resetVnPay, resetMomo]);

  // Stay disabled after a successful call: the browser is leaving for the gateway.
  const redirecting = vnPayMutation.isPending || momoMutation.isPending
    || (vnPayMutation.isSuccess && !error) || (momoMutation.isSuccess && !error);

  const copy = async (label: string, value: string) => {
    try {
      await navigator.clipboard.writeText(value);
      setCopied(label);
      window.setTimeout(() => setCopied((c) => (c === label ? null : c)), 2000);
    } catch {
      // Clipboard blocked (permissions, http): the value is on screen to copy by hand.
    }
  };

  if (methodsQuery.isLoading || !active) return null;

  const shownError = error ?? (method === 'VIETQR' ? vietQrQuery.error : null);
  const errorKey = shownError ? domesticPaymentErrorKey(shownError) : null;
  const errorText = shownError
    ? errorKey
      ? t(`booking.domestic.${errorKey}`)
      : shownError instanceof Error && shownError.message
        ? shownError.message
        : t('errors.somethingWentWrong')
    : null;

  const select = (code: DomesticMethodCode) => {
    setError(null);
    setSelected(code);
  };

  const qr = method === 'VIETQR' ? vietQrQuery.data : undefined;

  return (
    <section
      aria-labelledby="domestic-payment-title"
      data-testid="domestic-payment-panel"
      className="rounded-2xl border border-brand-forest/15 bg-white p-6 text-brand-ink shadow-sm"
    >
      <h3 id="domestic-payment-title" className="font-serif text-xl font-medium text-brand-forest">
        {t('booking.domestic.title')}
      </h3>
      <p className="mt-1 text-xs leading-5 text-brand-ink/65">{t('booking.domestic.lead')}</p>

      {methods.length > 1 ? (
        <div role="tablist" aria-label={t('booking.domestic.methodsLabel')} className="mt-4 flex flex-wrap gap-2">
          {methods.map((m) => (
            <button
              key={m.method}
              type="button"
              role="tab"
              id={`domestic-tab-${m.method}`}
              aria-selected={method === m.method}
              aria-controls="domestic-payment-tabpanel"
              onClick={() => select(m.method)}
              className={`rounded-full px-4 py-2 text-xs font-semibold uppercase tracking-wider transition ${
                method === m.method
                  ? 'bg-brand-forest text-white'
                  : 'border border-brand-forest/20 bg-brand-paper/50 text-brand-forest hover:bg-brand-forest/10'
              }`}
            >
              {DOMESTIC_METHOD_NAMES[m.method]}
            </button>
          ))}
        </div>
      ) : null}

      <div
        id="domestic-payment-tabpanel"
        role={methods.length > 1 ? 'tabpanel' : undefined}
        aria-labelledby={methods.length > 1 ? `domestic-tab-${method}` : undefined}
      >
        {active.sandbox ? (
          <p className="mt-4 rounded-xl border border-amber-200 bg-amber-50 px-4 py-2 text-xs text-amber-800">
            {t('booking.domestic.sandbox')}
          </p>
        ) : null}

        {errorText ? (
          <p role="alert" className="mt-4 rounded-xl border border-red-200 bg-red-50 px-4 py-3 text-xs text-red-700">
            {errorText}
          </p>
        ) : null}

        {method === 'VIETQR' && (
          <div className="mt-5">
            {vietQrQuery.isLoading ? (
              <p role="status" className="text-xs text-brand-ink/60">{t('booking.domestic.qrLoading')}</p>
            ) : qr ? (
              <div className="grid gap-5 sm:grid-cols-[200px_1fr] sm:items-center">
                {/* eslint-disable-next-line @next/next/no-img-element -- remote QR rendered by img.vietqr.io */}
                <img
                  src={qr.qrImageUrl}
                  alt={`${t('booking.domestic.qrAlt')} ${qr.transferContent}`}
                  width={192}
                  height={192}
                  className="h-48 w-48 rounded-xl border border-brand-forest/10 bg-white object-contain p-2"
                />
                <div>
                  <p className="text-xs leading-5 text-brand-ink/65">{t('booking.domestic.qrHint')}</p>
                  <dl className="mt-3 space-y-2 text-xs">
                    <div>
                      <dt className="text-brand-ink/55">{t('booking.domestic.bank')}</dt>
                      <dd className="font-semibold">{qr.bankId}</dd>
                    </div>
                    <div>
                      <dt className="text-brand-ink/55">{t('booking.domestic.accountNo')}</dt>
                      <dd className="flex items-center gap-2 font-mono font-semibold">
                        {qr.accountNo}
                        <CopyButton label={t(copied === 'account' ? 'booking.domestic.copied' : 'booking.domestic.copy')}
                          onClick={() => copy('account', qr.accountNo)} />
                      </dd>
                    </div>
                    <div>
                      <dt className="text-brand-ink/55">{t('booking.domestic.accountName')}</dt>
                      <dd className="font-semibold">{qr.accountName}</dd>
                    </div>
                    <div>
                      <dt className="text-brand-ink/55">{t('booking.domestic.amount')}</dt>
                      <dd className="font-semibold text-brand-forest">
                        {new Intl.NumberFormat('vi-VN').format(qr.amount)} VND
                      </dd>
                    </div>
                    <div>
                      <dt className="text-brand-ink/55">{t('booking.domestic.transferNote')}</dt>
                      <dd className="flex items-center gap-2">
                        <span className="rounded bg-amber-100 px-2 py-0.5 font-mono font-bold text-amber-900">
                          {qr.transferContent}
                        </span>
                        <CopyButton label={t(copied === 'note' ? 'booking.domestic.copied' : 'booking.domestic.copy')}
                          onClick={() => copy('note', qr.transferContent)} />
                      </dd>
                    </div>
                  </dl>
                </div>
              </div>
            ) : null}
          </div>
        )}

        {method === 'VNPAY' && (
          <div className="mt-5">
            <p className="text-xs leading-5 text-brand-ink/65">{t('booking.domestic.vnpayHint')}</p>
            <button
              type="button"
              disabled={redirecting}
              onClick={() => { setError(null); vnPayMutation.mutate(); }}
              className="mt-3 rounded-full bg-brand-forest px-6 py-3 text-xs font-semibold uppercase tracking-wider text-white transition hover:bg-brand-forest-deep disabled:opacity-50"
            >
              {redirecting ? t('booking.domestic.redirecting') : `${t('booking.domestic.payWith')} VNPay`}
            </button>
          </div>
        )}

        {method === 'MOMO' && (
          <div className="mt-5">
            <p className="text-xs leading-5 text-brand-ink/65">{t('booking.domestic.momoHint')}</p>
            <button
              type="button"
              disabled={redirecting}
              onClick={() => { setError(null); momoMutation.mutate(); }}
              className="mt-3 rounded-full bg-[#A50064] px-6 py-3 text-xs font-semibold uppercase tracking-wider text-white transition hover:opacity-90 disabled:opacity-50"
            >
              {redirecting ? t('booking.domestic.redirecting') : `${t('booking.domestic.payWith')} MoMo`}
            </button>
          </div>
        )}
      </div>
    </section>
  );
}

function CopyButton({ label, onClick }: { label: string; onClick: () => void }) {
  return (
    <button
      type="button"
      onClick={onClick}
      className="rounded-full border border-brand-forest/25 px-2 py-0.5 font-sans text-[10px] font-semibold uppercase tracking-wider text-brand-forest hover:bg-brand-forest/10"
    >
      {label}
    </button>
  );
}
