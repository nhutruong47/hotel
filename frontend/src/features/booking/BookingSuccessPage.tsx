'use client';

import { useEffect, useMemo, useState } from 'react';
import Link from 'next/link';
import { useSearchParams } from 'next/navigation';
import { useMutation, useQuery } from '@tanstack/react-query';
import { type BookingDraft } from './bookingUtils';
import { useCurrency, useDateFormat, useTranslation } from '../../shared/i18n/hooks';
import { useVillaText } from '../villas/useVillaText';
import { apiErrorMessage } from '../../shared/i18n/apiErrors';
import { api, API_PATHS, ApiError } from '../../shared/api/client';
import { DomesticPaymentPanel } from './DomesticPaymentPanel';
import { GATEWAY_NAMES, parseGatewayReturn } from './domesticPayment';

type BookingSuccess = BookingDraft & {
  reference: string;
  bookingId: number;
  guestName: string;
  email: string;
  phone: string;
  notes?: string;
  paymentMethod: string;
  status: string;
};

type BookingDetail = {
  id: number;
  status: string;
  totalPrice: number;
  paidAmount: number;
  paymentStatus: string;
};

const PAID_STATUSES = ['PAID', 'CHECKED_IN', 'CHECKED_OUT', 'COMPLETED'];

function readSuccess(): BookingSuccess | null {
  const raw = window.sessionStorage.getItem('nhu.bookingSuccess');

  if (!raw) {
    return null;
  }

  try {
    return JSON.parse(raw) as BookingSuccess;
  } catch {
    return null;
  }
}

export const BookingSuccessPage = () => {
  const { t, tOr, lang } = useTranslation();
  // Booking amounts are VND; this follows the guest's VND/USD setting like the rest of the site.
  const { formatCurrency } = useCurrency();
  const { formatDate } = useDateFormat();
  const villaText = useVillaText();
  const statusLabel = (status?: string | null) => (status ? tOr(`bookings.status.${status}`, status) : '—');
  const params = useSearchParams();
  const gatewayReturn = useMemo(() => parseGatewayReturn(params), [params]);
  const stored = useMemo(() => readSuccess(), []);
  // Back from VNPay/MoMo the gateway reference names the booking; the tab may hold another one.
  const bookingId = gatewayReturn?.bookingId ?? stored?.bookingId ?? null;
  const initialBooking = stored && stored.bookingId === bookingId ? stored : null;
  const reference = params.get('ref') ?? initialBooking?.reference ?? (bookingId ? `NV-${bookingId}` : 'NV-PENDING');

  const [paymentMsg, setPaymentMsg] = useState<string | null>(null);
  const [sawPending, setSawPending] = useState(false);

  const bookingQuery = useQuery<BookingDetail>({
    queryKey: ['booking', String(bookingId)],
    queryFn: () => api.get<BookingDetail>(API_PATHS.bookings.booking(bookingId!)),
    enabled: bookingId != null,
    retry: false,
    // Poll until the IPN / SePay webhook confirms the booking; faster right after a gateway return.
    refetchInterval: (query) =>
      query.state.data?.status === 'PENDING_PAYMENT' ? (gatewayReturn ? 4000 : 10_000) : false,
  });
  const bookingDetail = bookingQuery.data ?? null;
  const awaitingPayment = bookingDetail?.status === 'PENDING_PAYMENT';
  const paid = bookingDetail != null && PAID_STATUSES.includes(bookingDetail.status);

  useEffect(() => {
    if (awaitingPayment) setSawPending(true);
  }, [awaitingPayment]);

  const amountDue = Number(bookingDetail?.totalPrice ?? initialBooking?.total ?? 0);

  const paymentMutation = useMutation<unknown, ApiError, void>({
    mutationFn: async () => {
      if (!bookingId) {
        throw new ApiError(0, 'NO_BOOKING', t('errors.somethingWentWrong'));
      }
      return api.post<unknown>(API_PATHS.payments.create, {
        bookingId,
        amount: amountDue,
        method: 'BANK_TRANSFER',
        notes: 'Khách hàng thanh toán qua QR code.',
      });
    },
    onSuccess: () => setPaymentMsg(t('booking.paymentSent')),
    onError: (err) => setPaymentMsg(apiErrorMessage(err, lang, t)),
  });

  const gatewayName = gatewayReturn ? GATEWAY_NAMES[gatewayReturn.gateway] : '';
  const banner = paid && (gatewayReturn || sawPending)
    ? { tone: 'ok' as const, text: t('booking.domestic.paidConfirmed') }
    : awaitingPayment && gatewayReturn
      ? gatewayReturn.outcome === 'paid'
        ? { tone: 'wait' as const, text: t('booking.domestic.returnPending').replace('{gateway}', gatewayName) }
        : gatewayReturn.outcome === 'failed'
          ? { tone: 'error' as const, text: t('booking.domestic.returnFailed').replace('{gateway}', gatewayName) }
          : { tone: 'wait' as const, text: t('booking.domestic.returnSandbox') }
      : null;

  const paymentSection = bookingDetail ? (
    <>
      <div className="mt-6 rounded-[1.25rem] border border-brand-stone bg-brand-sand/40 p-4">
        <p className="text-xs font-semibold uppercase tracking-[0.18em] text-brand-forest">
          {t('booking.payment')}
        </p>
        <div className="mt-2 flex flex-wrap items-center justify-between gap-4 text-sm text-brand-ink/72">
          <span>
            {t('booking.paidAmount')} {formatCurrency(Number(bookingDetail.paidAmount ?? 0))} / {formatCurrency(amountDue)}
          </span>
          <span className="rounded-full bg-brand-forest px-3 py-1 text-[11px] uppercase tracking-[0.18em] text-brand-white">
            {String(bookingDetail.paymentStatus ?? 'PENDING')}
          </span>
        </div>
      </div>

      {awaitingPayment && bookingId ? (
        <div className="mt-6">
          <DomesticPaymentPanel bookingId={bookingId} onUnpayable={() => void bookingQuery.refetch()} />
          <div className="mt-6 flex flex-wrap gap-3">
            <button
              type="button"
              onClick={() => { setPaymentMsg(null); paymentMutation.mutate(); }}
              disabled={paymentMutation.isPending}
              className="inline-flex min-h-11 items-center justify-center rounded-full bg-brand-forest px-5 text-xs font-semibold uppercase tracking-[0.14em] text-brand-white disabled:opacity-60"
            >
              {paymentMutation.isPending ? t('booking.sendingPayment') : t('booking.notifyPayment')}
            </button>
            {paymentMsg ? <span className="self-center w-full text-xs text-brand-forest mt-2">{paymentMsg}</span> : null}
          </div>
        </div>
      ) : null}
    </>
  ) : null;

  return (
    <section className="min-h-screen bg-brand-forest-deep px-5 pb-24 pt-32 text-brand-paper sm:px-8 lg:px-12 lg:pt-40">
      <div className="mx-auto max-w-[980px] rounded-[2rem] border border-brand-white/12 bg-brand-white/8 p-6 shadow-[0_30px_110px_rgba(8,17,14,0.28)] backdrop-blur-xl sm:p-10">
        <p className="mb-5 text-xs font-semibold uppercase tracking-[0.22em] text-brand-sage-light">{t('booking.successEyebrow')}</p>
        <Link href="/" className="inline-block mb-6 text-xs font-semibold uppercase tracking-[0.22em] text-brand-sage hover:text-brand-white transition-colors">
          &larr; {t('auth.backToHome')}
        </Link>
        <h1 className="max-w-[12ch] text-5xl leading-[1.04] text-brand-white sm:text-7xl">
          {t('booking.successTitle')}
        </h1>
        <p className="mt-6 max-w-2xl text-base leading-8 text-brand-paper/72">
          {t('booking.successRef')} {reference}. {t('booking.successLead')}
        </p>

        {banner ? (
          <p
            role={banner.tone === 'error' ? 'alert' : 'status'}
            data-testid="gateway-return-banner"
            className={`mt-8 rounded-[1.25rem] px-5 py-4 text-sm ${
              banner.tone === 'ok'
                ? 'bg-brand-sage/25 text-brand-white'
                : banner.tone === 'error'
                  ? 'bg-red-100 text-red-800'
                  : 'bg-amber-100 text-amber-900'
            }`}
          >
            {banner.text}
          </p>
        ) : null}

        {initialBooking ? (
          <div className="mt-10 rounded-[1.5rem] bg-brand-paper p-6 text-brand-ink">
            <h2 className="text-3xl text-brand-charcoal">{villaText.villaName(initialBooking.villaName)}</h2>
            <dl className="mt-6 grid gap-4 text-sm sm:grid-cols-2">
              <div>
                <dt className="font-semibold text-brand-charcoal">{t('booking.guestName')}</dt>
                <dd className="mt-1 text-brand-ink/62">{initialBooking.guestName}</dd>
              </div>
              <div>
                <dt className="font-semibold text-brand-charcoal">{t('booking.status')}</dt>
                <dd className="mt-1 text-brand-ink/62">
                  {statusLabel(bookingDetail ? bookingDetail.status : initialBooking.status)}
                </dd>
              </div>
              <div>
                <dt className="font-semibold text-brand-charcoal">{t('booking.dates')}</dt>
                <dd className="mt-1 text-brand-ink/62">{formatDate(initialBooking.checkIn)} {t('common.to')} {formatDate(initialBooking.checkOut)}</dd>
              </div>
              <div>
                <dt className="font-semibold text-brand-charcoal">{t('booking.total')}</dt>
                <dd className="mt-1 text-brand-ink/62" data-testid="booking-success-total">{formatCurrency(initialBooking.total)}</dd>
              </div>
              <div>
                <dt className="font-semibold text-brand-charcoal">{t('forms.email')}</dt>
                <dd className="mt-1 text-brand-ink/62">{initialBooking.email || '—'}</dd>
              </div>
              <div>
                <dt className="font-semibold text-brand-charcoal">{t('forms.phone')}</dt>
                <dd className="mt-1 text-brand-ink/62">{initialBooking.phone || '—'}</dd>
              </div>
            </dl>

            {paymentSection}
          </div>
        ) : bookingDetail ? (
          <div className="mt-10 rounded-[1.5rem] bg-brand-paper p-6 text-brand-ink">
            <dl className="grid gap-4 text-sm sm:grid-cols-2">
              <div>
                <dt className="font-semibold text-brand-charcoal">{t('booking.status')}</dt>
                <dd className="mt-1 text-brand-ink/62">{statusLabel(bookingDetail.status)}</dd>
              </div>
            </dl>
            {paymentSection}
          </div>
        ) : (
          <div className="mt-10 rounded-[1.5rem] bg-brand-paper p-6 text-brand-ink">
            <p>
              {t('booking.noDetails')}
            </p>
          </div>
        )}

        <div className="mt-9 flex flex-col gap-3 sm:flex-row">
          <Link
            href="/my-bookings"
            className="inline-flex min-h-12 items-center justify-center rounded-full bg-brand-paper px-6 text-xs font-semibold uppercase tracking-[0.14em] text-brand-forest-deep"
          >
            {t('booking.viewMyBookings')}
          </Link>
          <Link
            href="/villas"
            className="inline-flex min-h-12 items-center justify-center rounded-full border border-brand-paper/40 px-6 text-xs font-semibold uppercase tracking-[0.14em] text-brand-paper"
          >
            {t('booking.exploreMoreVillas')}
          </Link>
        </div>
      </div>
    </section>
  );
};
