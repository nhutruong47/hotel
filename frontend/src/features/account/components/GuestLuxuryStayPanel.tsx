'use client';

import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api, API_PATHS } from '../../../shared/api/client';
import { integrationsApi, type EInvoiceResponse, type SmartLockCodeResponse } from '../../../shared/api/integrations';
import { DomesticPaymentPanel } from '../../booking/DomesticPaymentPanel';

type EkycRecord = {
  id: number;
  documentType: string;
  fullName: string;
  idNumberMasked: string;
  nationality: string;
  provider: string;
  verifiedAt: string;
};

/**
 * Unified Guest Self-Service Luxury Panel for /account/bookings/[id]:
 * - Domestic VietQR / VNPay / MoMo checkout (when PENDING_PAYMENT)
 * - Smart Lock Self Check-in PIN (when PAID / CHECKED_IN)
 * - Online eKYC Check-in (CCCD / Passport)
 * - VAT e-Invoice (Hóa đơn đỏ)
 */
export function GuestLuxuryStayPanel({ bookingId, status }: { bookingId: string | number; status: string }) {
  const qc = useQueryClient();
  const [taxCode, setTaxCode] = useState('');
  const [companyName, setCompanyName] = useState('');
  const [companyAddress, setCompanyAddress] = useState('');
  const [ekycName, setEkycName] = useState('');
  const [ekycId, setEkycId] = useState('');
  const [ekycType, setEkycType] = useState('CCCD');
  const [feedback, setFeedback] = useState<string | null>(null);

  const isConfirmed = ['PAID', 'CHECKED_IN', 'CHECKED_OUT', 'COMPLETED'].includes(status);

  const smartLockQuery = useQuery<SmartLockCodeResponse>({
    queryKey: ['smartlock', bookingId],
    queryFn: () => integrationsApi.getSmartLockCode(bookingId),
    enabled: isConfirmed,
  });

  const eInvoiceQuery = useQuery<EInvoiceResponse>({
    queryKey: ['einvoice', bookingId],
    queryFn: () => integrationsApi.getEInvoice(bookingId),
    enabled: isConfirmed,
  });

  const ekycQuery = useQuery<EkycRecord[]>({
    queryKey: ['ekyc', bookingId],
    queryFn: () => api.get<EkycRecord[]>(API_PATHS.integrations.ekyc(bookingId)),
    enabled: isConfirmed,
  });

  const issueInvoiceMutation = useMutation({
    mutationFn: () =>
      integrationsApi.issueEInvoice(bookingId, { taxCode, companyName, companyAddress }),
    onSuccess: () => {
      setFeedback('Đã phát hành hóa đơn VAT điện tử thành công.');
      void qc.invalidateQueries({ queryKey: ['einvoice', bookingId] });
    },
    onError: (err: Error) => setFeedback(err.message),
  });

  const submitEkycMutation = useMutation({
    mutationFn: async () => {
      const fd = new FormData();
      fd.append('documentType', ekycType);
      fd.append('fullName', ekycName);
      fd.append('idNumber', ekycId);
      fd.append('nationality', 'VN');
      return api.post(API_PATHS.integrations.ekyc(bookingId), undefined, { body: fd });
    },
    onSuccess: () => {
      setFeedback('Đã xác thực eKYC check-in online thành công.');
      setEkycId('');
      void qc.invalidateQueries({ queryKey: ['ekyc', bookingId] });
    },
    onError: (err: Error) => setFeedback(err.message),
  });

  return (
    <div className="mt-8 space-y-6">
      {status === 'PENDING_PAYMENT' && <DomesticPaymentPanel bookingId={bookingId} />}

      {feedback && (
        <div className="rounded-2xl border border-brand-forest/20 bg-brand-sage/15 px-4 py-3 text-xs font-medium text-brand-forest">
          {feedback}
        </div>
      )}

      {isConfirmed && (
        <div className="grid gap-6 lg:grid-cols-3">
          {/* 1. Smart Lock Self Check-in */}
          <div className="rounded-3xl border border-brand-forest/15 bg-white p-5 shadow-sm">
            <p className="text-[0.65rem] font-semibold uppercase tracking-[0.18em] text-brand-forest/65">
              Smart Lock · Self Check-in
            </p>
            <h3 className="mt-1 font-serif text-lg font-medium text-brand-forest">Mã PIN Mở Cửa Villa</h3>
            {smartLockQuery.data?.provisioned ? (
              <div className="mt-4 space-y-2">
                <div className="rounded-2xl bg-brand-forest-deep px-4 py-3 text-center font-mono text-2xl font-bold tracking-[0.28em] text-amber-200">
                  {smartLockQuery.data.pinCode}
                </div>
                <p className="text-[0.7rem] text-brand-ink/65">
                  Trạng thái: <span className="font-semibold text-emerald-700">{smartLockQuery.data.status}</span>
                </p>
                <p className="text-[0.7rem] text-brand-ink/55">
                  Hiệu lực: {smartLockQuery.data.validFrom?.slice(0, 16).replace('T', ' ')} →{' '}
                  {smartLockQuery.data.validTo?.slice(0, 16).replace('T', ' ')}
                </p>
              </div>
            ) : (
              <p className="mt-3 text-xs text-brand-ink/60">
                Mã mở cửa tự động sẽ được cấp ngay sau khi xác nhận thanh toán hoặc trước giờ nhận phòng 14:00.
              </p>
            )}
          </div>

          {/* 2. Online eKYC Check-in */}
          <div className="rounded-3xl border border-brand-forest/15 bg-white p-5 shadow-sm">
            <p className="text-[0.65rem] font-semibold uppercase tracking-[0.18em] text-brand-forest/65">
              Online Check-in · eKYC
            </p>
            <h3 className="mt-1 font-serif text-lg font-medium text-brand-forest">Khai báo lưu trú</h3>
            {ekycQuery.data && ekycQuery.data.length > 0 ? (
              <div className="mt-3 space-y-2 text-xs">
                <span className="inline-block rounded-full bg-emerald-100 px-3 py-1 font-semibold text-emerald-800">
                  ✓ Đã xác thực ({ekycQuery.data[0].documentType})
                </span>
                <p className="text-brand-ink/80">Họ tên: <strong>{ekycQuery.data[0].fullName}</strong></p>
                <p className="font-mono text-brand-ink/65">Số giấy tờ: {ekycQuery.data[0].idNumberMasked}</p>
              </div>
            ) : (
              <div className="mt-3 space-y-2.5">
                <select
                  value={ekycType}
                  onChange={(e) => setEkycType(e.target.value)}
                  className="w-full rounded-xl border border-brand-forest/20 px-3 py-2 text-xs"
                >
                  <option value="CCCD">CCCD gắn chip</option>
                  <option value="PASSPORT">Hộ chiếu (Passport)</option>
                </select>
                <input
                  value={ekycName}
                  onChange={(e) => setEkycName(e.target.value)}
                  placeholder="Họ và tên trên giấy tờ"
                  className="w-full rounded-xl border border-brand-forest/20 px-3 py-2 text-xs"
                />
                <input
                  value={ekycId}
                  onChange={(e) => setEkycId(e.target.value)}
                  placeholder="Số CCCD / Hộ chiếu"
                  className="w-full rounded-xl border border-brand-forest/20 px-3 py-2 text-xs"
                />
                <button
                  type="button"
                  disabled={!ekycName.trim() || !ekycId.trim() || submitEkycMutation.isPending}
                  onClick={() => submitEkycMutation.mutate()}
                  className="w-full rounded-full bg-brand-forest py-2 text-xs font-semibold uppercase tracking-wider text-white disabled:opacity-50"
                >
                  {submitEkycMutation.isPending ? 'Đang xác thực...' : 'Xác thực Check-in Online'}
                </button>
              </div>
            )}
          </div>

          {/* 3. VAT e-Invoice */}
          <div className="rounded-3xl border border-brand-forest/15 bg-white p-5 shadow-sm">
            <p className="text-[0.65rem] font-semibold uppercase tracking-[0.18em] text-brand-forest/65">
              VAT 10% · e-Invoice
            </p>
            <h3 className="mt-1 font-serif text-lg font-medium text-brand-forest">Hóa đơn điện tử</h3>
            {eInvoiceQuery.data?.issued ? (
              <div className="mt-3 space-y-1.5 text-xs">
                <span className="inline-block rounded-full bg-emerald-100 px-3 py-1 font-semibold text-emerald-800">
                  ✓ Đã phát hành
                </span>
                <p>Số HĐ: <strong className="font-mono">{eInvoiceQuery.data.invoiceNumber}</strong></p>
                <p>Mã tra cứu: <strong className="font-mono">{eInvoiceQuery.data.lookupCode}</strong></p>
                {eInvoiceQuery.data.companyName && <p>Đơn vị: {eInvoiceQuery.data.companyName}</p>}
              </div>
            ) : (
              <div className="mt-3 space-y-2.5">
                <input
                  value={taxCode}
                  onChange={(e) => setTaxCode(e.target.value)}
                  placeholder="Mã số thuế (MST)"
                  className="w-full rounded-xl border border-brand-forest/20 px-3 py-2 text-xs"
                />
                <input
                  value={companyName}
                  onChange={(e) => setCompanyName(e.target.value)}
                  placeholder="Tên công ty / Cá nhân"
                  className="w-full rounded-xl border border-brand-forest/20 px-3 py-2 text-xs"
                />
                <input
                  value={companyAddress}
                  onChange={(e) => setCompanyAddress(e.target.value)}
                  placeholder="Địa chỉ xuất hóa đơn"
                  className="w-full rounded-xl border border-brand-forest/20 px-3 py-2 text-xs"
                />
                <button
                  type="button"
                  disabled={!companyName.trim() || issueInvoiceMutation.isPending}
                  onClick={() => issueInvoiceMutation.mutate()}
                  className="w-full rounded-full border border-brand-forest bg-white py-2 text-xs font-semibold uppercase tracking-wider text-brand-forest transition hover:bg-brand-forest hover:text-white disabled:opacity-50"
                >
                  {issueInvoiceMutation.isPending ? 'Đang phát hành...' : 'Yêu cầu xuất hóa đơn VAT'}
                </button>
              </div>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
