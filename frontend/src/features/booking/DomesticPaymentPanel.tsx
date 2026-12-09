'use client';

import { useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import { integrationsApi, trackProductEvent, type VietQrPayload } from '../../shared/api/integrations';

/**
 * Domestic Vietnam Checkout options: Dynamic VietQR (SePay auto-reconcile), VNPay, and MoMo.
 */
export function DomesticPaymentPanel({ bookingId }: { bookingId: number | string }) {
  const [method, setMethod] = useState<'VIETQR' | 'VNPAY' | 'MOMO'>('VIETQR');
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const vietQrQuery = useQuery<VietQrPayload>({
    queryKey: ['payments', 'vietqr', bookingId],
    queryFn: () => integrationsApi.getVietQr(bookingId),
    enabled: method === 'VIETQR',
  });

  const vnPayMutation = useMutation({
    mutationFn: () => integrationsApi.createVnPayCheckout(bookingId),
    onSuccess: (res) => {
      trackProductEvent('checkout_redirect', { gateway: 'VNPAY', bookingId });
      if (res.paymentUrl) window.location.href = res.paymentUrl;
    },
    onError: (err: Error) => setErrorMsg(err.message),
  });

  const momoMutation = useMutation({
    mutationFn: () => integrationsApi.createMomoCheckout(bookingId),
    onSuccess: (res) => {
      trackProductEvent('checkout_redirect', { gateway: 'MOMO', bookingId });
      if (res.payUrl) window.location.href = res.payUrl;
    },
    onError: (err: Error) => setErrorMsg(err.message),
  });

  return (
    <div className="rounded-2xl border border-brand-forest/15 bg-white p-6 shadow-sm">
      <h3 className="font-serif text-xl font-medium text-brand-forest">Thanh toán nội địa 24/7</h3>
      <p className="mt-1 text-xs text-brand-ink/65">
        Xác nhận tự động tức thì qua VietQR (SePay), cổng VNPay hoặc ví MoMo.
      </p>

      <div className="mt-4 flex flex-wrap gap-2">
        {(['VIETQR', 'VNPAY', 'MOMO'] as const).map((tab) => (
          <button
            key={tab}
            type="button"
            onClick={() => {
              setErrorMsg(null);
              setMethod(tab);
            }}
            className={`rounded-full px-4 py-2 text-xs font-semibold uppercase tracking-wider transition ${
              method === tab
                ? 'bg-brand-forest text-white'
                : 'border border-brand-forest/20 bg-brand-paper/50 text-brand-forest hover:bg-brand-forest/10'
            }`}
          >
            {tab === 'VIETQR' ? 'VietQR Chuyển khoản' : tab}
          </button>
        ))}
      </div>

      {errorMsg && (
        <div className="mt-4 rounded-xl border border-red-200 bg-red-50 px-4 py-3 text-xs text-red-700">
          {errorMsg}
        </div>
      )}

      {method === 'VIETQR' && (
        <div className="mt-5 grid gap-5 sm:grid-cols-[200px_1fr] sm:items-center">
          {vietQrQuery.isLoading ? (
            <p className="text-xs text-brand-ink/60">Đang tạo mã VietQR động...</p>
          ) : vietQrQuery.data ? (
            <>
              <img
                src={vietQrQuery.data.qrImageUrl}
                alt={`VietQR ${vietQrQuery.data.transferContent}`}
                className="h-48 w-48 rounded-xl border border-brand-forest/10 bg-white object-contain p-2"
              />
              <dl className="space-y-2 text-xs">
                <div>
                  <dt className="text-brand-ink/55">Ngân hàng</dt>
                  <dd className="font-semibold text-brand-ink">{vietQrQuery.data.bankId}</dd>
                </div>
                <div>
                  <dt className="text-brand-ink/55">Số tài khoản / Chủ tài khoản</dt>
                  <dd className="font-mono font-semibold text-brand-ink">
                    {vietQrQuery.data.accountNo} — {vietQrQuery.data.accountName}
                  </dd>
                </div>
                <div>
                  <dt className="text-brand-ink/55">Số tiền chính xác</dt>
                  <dd className="font-semibold text-brand-forest">
                    {new Intl.NumberFormat('vi-VN').format(vietQrQuery.data.amount)} VND
                  </dd>
                </div>
                <div>
                  <dt className="text-brand-ink/55">Nội dung chuyển khoản (bắt buộc)</dt>
                  <dd className="inline-block rounded bg-amber-100 px-2 py-0.5 font-mono font-bold text-amber-900">
                    {vietQrQuery.data.transferContent}
                  </dd>
                </div>
              </dl>
            </>
          ) : null}
        </div>
      )}

      {method === 'VNPAY' && (
        <div className="mt-5">
          <button
            type="button"
            disabled={vnPayMutation.isPending}
            onClick={() => vnPayMutation.mutate()}
            className="rounded-full bg-brand-forest px-6 py-3 text-xs font-semibold uppercase tracking-wider text-white transition hover:bg-brand-forest-deep disabled:opacity-50"
          >
            {vnPayMutation.isPending ? 'Đang chuyển tới VNPay...' : 'Thanh toán qua cổng VNPay →'}
          </button>
        </div>
      )}

      {method === 'MOMO' && (
        <div className="mt-5">
          <button
            type="button"
            disabled={momoMutation.isPending}
            onClick={() => momoMutation.mutate()}
            className="rounded-full bg-[#A50064] px-6 py-3 text-xs font-semibold uppercase tracking-wider text-white transition hover:opacity-90 disabled:opacity-50"
          >
            {momoMutation.isPending ? 'Đang kết nối ví MoMo...' : 'Thanh toán bằng Ví MoMo →'}
          </button>
        </div>
      )}
    </div>
  );
}
