'use client';

import Link from 'next/link';
import { useQuery } from '@tanstack/react-query';
import { api, API_PATHS } from '../../shared/api/client';
import { useCurrency, useDateFormat, useTranslation } from '../../shared/i18n/hooks';
import { interpolate } from '../../shared/i18n/format';

type AccountDashboard = {
  totalBookings: number;
  upcomingCount: number;
  currentCount: number;
  completedCount: number;
  cancelledCount: number;
  wishlistCount: number;
  unreadNotifications: number;
  totalSpent: number | string;
  nextStay?: {
    id: number;
    checkInDate?: string;
    checkOutDate?: string;
    status?: string;
    totalPrice?: number | string;
    room?: { roomNumber?: string; imageUrl?: string };
  } | null;
};

export function AccountDashboardPage() {
  const { t, tOr } = useTranslation();
  const { formatCurrency } = useCurrency();
  const { formatDate } = useDateFormat();

  const dashboard = useQuery({
    queryKey: ['account-dashboard'],
    queryFn: () => api.get<AccountDashboard>(API_PATHS.accountDashboard),
    retry: false,
  });

  if (dashboard.isLoading || !dashboard.data) {
    return <div className="h-72 animate-pulse rounded-2xl bg-brand-paper" />;
  }

  const data = dashboard.data;
  const metrics = [
    { id: 'bookings', label: t('account.dashboard.metricBookings'), value: data.totalBookings, href: '/account/bookings' },
    { id: 'upcoming', label: t('account.dashboard.metricUpcoming'), value: data.upcomingCount, href: '/account/bookings' },
    { id: 'wishlist', label: t('account.dashboard.metricWishlist'), value: data.wishlistCount, href: '/account/wishlist' },
    { id: 'unread', label: t('account.dashboard.metricUnread'), value: data.unreadNotifications, href: '/account/notifications' },
  ];
  const nextStatus = data.nextStay?.status;

  return (
    <div>
      <div className="mb-7">
        <p className="text-xs font-semibold uppercase tracking-[0.22em] text-brand-sage">{t('account.eyebrow')}</p>
        <h1 className="mt-2 text-4xl text-brand-charcoal sm:text-5xl">{t('account.dashboard.title')}</h1>
      </div>

      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        {metrics.map(({ id, label, value, href }) => (
          <Link key={id} href={href} className="rounded-2xl bg-brand-paper p-6 shadow-[0_4px_24px_rgba(32,52,43,0.07)] transition hover:-translate-y-0.5">
            <p className="text-xs font-semibold uppercase tracking-[0.14em] text-brand-ink/45">{label}</p>
            <p className="mt-3 text-3xl text-brand-charcoal">{value}</p>
          </Link>
        ))}
      </div>

      <div className="mt-6 grid gap-6 lg:grid-cols-[1.1fr_0.9fr]">
        <section className="rounded-2xl bg-brand-paper p-6 shadow-[0_4px_24px_rgba(32,52,43,0.07)]">
          <h2 className="text-xl font-semibold text-brand-charcoal">{t('account.dashboard.nextStay')}</h2>
          {data.nextStay ? (
            <div className="mt-5 rounded-xl bg-brand-white p-5">
              <p className="text-sm font-semibold uppercase tracking-[0.14em] text-brand-sage">
                {interpolate(t('account.bookingNumber'), { id: data.nextStay.id })}
              </p>
              <p className="mt-3 text-2xl text-brand-charcoal">{data.nextStay.room?.roomNumber ?? t('account.dashboard.villaStay')}</p>
              <p className="mt-2 text-sm text-brand-ink/62">
                {formatDate(data.nextStay.checkInDate)} → {formatDate(data.nextStay.checkOutDate)}
                {nextStatus ? ` · ${tOr(`bookings.status.${nextStatus}`, nextStatus)}` : ''}
              </p>
              <p className="mt-3 text-sm font-semibold text-brand-forest">{formatCurrency(data.nextStay.totalPrice)}</p>
              <Link href={`/account/bookings/${data.nextStay.id}`} className="mt-5 inline-flex min-h-11 items-center rounded-full bg-brand-forest px-5 text-xs font-semibold uppercase tracking-[0.14em] text-brand-white">
                {t('account.dashboard.viewBooking')}
              </Link>
            </div>
          ) : (
            <div className="mt-5 rounded-xl bg-brand-white p-5 text-sm text-brand-ink/60">
              {t('account.dashboard.noNextStay')}
            </div>
          )}
        </section>

        <section className="rounded-2xl bg-brand-paper p-6 shadow-[0_4px_24px_rgba(32,52,43,0.07)]">
          <h2 className="text-xl font-semibold text-brand-charcoal">{t('account.dashboard.lifetime')}</h2>
          <dl className="mt-5 grid gap-4 text-sm">
            {[
              { id: 'current', label: t('account.dashboard.currentStays'), value: data.currentCount },
              { id: 'completed', label: t('account.dashboard.completedStays'), value: data.completedCount },
              { id: 'cancelled', label: t('account.dashboard.cancelledStays'), value: data.cancelledCount },
              { id: 'total-spent', label: t('account.dashboard.totalSpent'), value: formatCurrency(data.totalSpent) },
            ].map(({ id, label, value }) => (
              <div key={id} className="flex items-center justify-between rounded-xl bg-brand-white px-4 py-3">
                <dt className="text-brand-ink/58">{label}</dt>
                <dd className="font-semibold text-brand-charcoal" data-testid={`account-${id}`}>{value}</dd>
              </div>
            ))}
          </dl>
        </section>
      </div>
    </div>
  );
}
