'use client';

import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api, API_PATHS } from '../../shared/api/client';
import { integrationsApi, type IntegrationsStatusResponse } from '../../shared/api/integrations';

type OtaCalendarRow = {
  id: number;
  roomId: number;
  channelName: string;
  icalImportUrl?: string | null;
  exportUrl: string;
  syncStatus: string;
  lastSyncedAt?: string | null;
  lastError?: string | null;
};

type AuditRow = {
  id: number;
  provider: string;
  operation: string;
  direction: string;
  status: string;
  httpStatus?: number | null;
  referenceId?: string | null;
  summary?: string | null;
  createdAt?: string;
};

const LABEL_MAP: Record<string, { name: string; desc: string }> = {
  objectStorageR2S3: { name: 'Cloudflare R2 / AWS S3', desc: 'Object storage & CDN cho ảnh biệt thự' },
  resendEmailApi: { name: 'Resend Transactional Email', desc: 'Gửi email xác nhận & hóa đơn PDF' },
  cloudflareTurnstile: { name: 'Cloudflare Turnstile', desc: 'Chống bot cho Register & AI Concierge' },
  sentryApm: { name: 'Sentry Error Tracking', desc: 'Giám sát lỗi & performance trace' },
  googleOAuth: { name: 'Google OAuth2', desc: 'Đăng nhập 1 chạm qua Google' },
  appleOAuth: { name: 'Apple Sign-In', desc: 'Đăng nhập 1 chạm qua Apple ID' },
  stripe: { name: 'Stripe Gateway', desc: 'Thẻ quốc tế Visa/Mastercard/Amex' },
  vietQrDynamic: { name: 'VietQR Động + SePay', desc: 'QR chuyển khoản điền sẵn tiền & mã đơn' },
  vnPay: { name: 'VNPay Gateway', desc: 'Thanh toán nội địa HMAC-SHA512' },
  momo: { name: 'MoMo Wallet', desc: 'Ví điện tử MoMo AIO v2' },
  zaloZns: { name: 'Zalo OA / ZNS', desc: 'Thông báo xác nhận đặt phòng & mã cửa' },
  smsFallback: { name: 'SMS Fallback (eSMS)', desc: 'Tin nhắn dự phòng khi không có Zalo' },
  mapsPlaces: { name: 'Maps & Nearby Places', desc: 'Chỉ đường & địa điểm quanh Hồ Tuyền Lâm' },
  fxExchangeRates: { name: 'Tỷ giá Ngoại tệ (FX)', desc: 'Quy đổi USD/EUR/KRW/AUD real-time' },
  postHogAnalytics: { name: 'PostHog Analytics', desc: 'Đo phễu đặt phòng server-side' },
  otaIcalSync: { name: 'OTA iCal 2-Way Sync', desc: 'Đồng bộ lịch Booking.com / Airbnb / Agoda' },
  smartLockTtLock: { name: 'Smart Lock (TTLock)', desc: 'Tự động cấp & thu hồi PIN mở cửa' },
  eInvoiceVat: { name: 'Hóa đơn điện tử (VAT)', desc: 'Xuất hóa đơn đỏ MISA / VNPT' },
  ekycOcr: { name: 'eKYC OCR Check-in', desc: 'Quét CCCD/Hộ chiếu check-in online' },
  openWeatherDalat: { name: 'OpenWeather Đà Lạt', desc: 'Thời tiết Hồ Tuyền Lâm + AI Concierge' },
  geminiAiConcierge: { name: 'Gemini AI Concierge', desc: 'Tư vấn biệt thự thông minh' },
  opsAlertBot: { name: 'Telegram / Slack Ops Bot', desc: 'Cảnh báo tức thời cho đội vận hành' },
};

export function IntegrationsPanel() {
  const qc = useQueryClient();
  const [providerFilter, setProviderFilter] = useState('');
  const [otaRoomId, setOtaRoomId] = useState('1');
  const [otaChannel, setOtaChannel] = useState('AIRBNB');
  const [otaImportUrl, setOtaImportUrl] = useState('');
  const [otaMessage, setOtaMessage] = useState<string | null>(null);

  const statusQuery = useQuery<IntegrationsStatusResponse>({
    queryKey: ['admin', 'integrations', 'status'],
    queryFn: () => integrationsApi.getAdminIntegrationStatus(),
  });

  const otaQuery = useQuery<OtaCalendarRow[]>({
    queryKey: ['admin', 'ota', 'calendars'],
    queryFn: () => api.get<OtaCalendarRow[]>(API_PATHS.integrations.otaCalendars),
  });

  const createOtaMutation = useMutation({
    mutationFn: () =>
      api.post<OtaCalendarRow>(API_PATHS.integrations.otaCalendars, {
        roomId: Number(otaRoomId),
        channelName: otaChannel,
        icalImportUrl: otaImportUrl.trim() || null,
      }),
    onSuccess: () => {
      setOtaImportUrl('');
      setOtaMessage('Đã thêm kênh đồng bộ OTA iCal thành công.');
      void qc.invalidateQueries({ queryKey: ['admin', 'ota', 'calendars'] });
    },
    onError: (err: Error) => setOtaMessage(err.message),
  });

  const syncOtaMutation = useMutation({
    mutationFn: (id: number) => api.post<{ calendarId: number; syncedEvents: number }>(API_PATHS.integrations.otaSync(id)),
    onSuccess: (res) => {
      setOtaMessage(`Đã đồng bộ xong kênh #${res.calendarId} (${res.syncedEvents} sự kiện).`);
      void qc.invalidateQueries({ queryKey: ['admin', 'ota', 'calendars'] });
    },
    onError: (err: Error) => setOtaMessage(err.message),
  });

  const auditQuery = useQuery<AuditRow[]>({
    queryKey: ['admin', 'integrations', 'audit', providerFilter],
    queryFn: () => api.get<AuditRow[]>(API_PATHS.integrations.adminAuditLogs(providerFilter || undefined)),
  });

  const sections: Array<{ title: string; badge: string; entries: Record<string, boolean> }> = statusQuery.data
    ? [
        { title: 'Phase 1 — Chuẩn Production Core', badge: 'MUST-HAVE', entries: statusQuery.data.phase1ProductionCore },
        { title: 'Phase 2 — Product Việt Nam & Quốc tế', badge: 'PRODUCT', entries: statusQuery.data.phase2ProductVnGlobal },
        { title: 'Phase 3 — Luxury Resort Enterprise', badge: 'BEYOND', entries: statusQuery.data.phase3LuxuryEnterprise },
      ]
    : [];

  return (
    <div className="space-y-8">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h2 className="font-serif text-2xl font-medium text-brand-forest">External API Integrations</h2>
          <p className="mt-1 text-sm text-brand-ink/70">
            Trạng thái cấu hình live/fallback của toàn bộ 15+ nhóm API ngoài (12-factor env, zero-recompilation).
          </p>
        </div>
        <button
          type="button"
          onClick={() => {
            void statusQuery.refetch();
            void auditQuery.refetch();
          }}
          className="rounded-full border border-brand-forest/20 bg-white px-4 py-2 text-xs font-semibold uppercase tracking-wider text-brand-forest transition hover:bg-brand-forest hover:text-white"
        >
          Làm mới trạng thái
        </button>
      </div>

      {statusQuery.isLoading ? (
        <div className="rounded-2xl border border-brand-forest/10 bg-white p-8 text-center text-sm text-brand-ink/60">
          Đang tải trạng thái tích hợp...
        </div>
      ) : statusQuery.isError ? (
        <div className="rounded-2xl border border-red-200 bg-red-50 p-6 text-sm text-red-700">
          Không thể tải trạng thái tích hợp. Cần quyền Manager hoặc Admin.
        </div>
      ) : (
        <div className="space-y-6">
          {sections.map((section) => (
            <div key={section.title} className="rounded-2xl border border-brand-forest/10 bg-white p-6 shadow-sm">
              <div className="mb-4 flex items-center justify-between">
                <h3 className="font-serif text-lg font-medium text-brand-forest">{section.title}</h3>
                <span className="rounded-full bg-brand-forest/10 px-3 py-1 font-mono text-[0.65rem] font-semibold tracking-widest text-brand-forest">
                  {section.badge}
                </span>
              </div>
              <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
                {Object.entries(section.entries).map(([key, enabled]) => {
                  const meta = LABEL_MAP[key] ?? { name: key, desc: '' };
                  return (
                    <div
                      key={key}
                      className="flex items-start justify-between gap-3 rounded-xl border border-brand-forest/10 bg-brand-paper/40 p-4"
                    >
                      <div className="min-w-0">
                        <p className="truncate text-sm font-semibold text-brand-ink">{meta.name}</p>
                        <p className="mt-0.5 text-xs text-brand-ink/65">{meta.desc}</p>
                      </div>
                      <span
                        className={`shrink-0 rounded-full px-2.5 py-0.5 text-[0.68rem] font-semibold uppercase tracking-wide ${
                          enabled
                            ? 'bg-emerald-100 text-emerald-800'
                            : 'bg-amber-100 text-amber-800'
                        }`}
                      >
                        {enabled ? 'LIVE' : 'FALLBACK'}
                      </span>
                    </div>
                  );
                })}
              </div>
            </div>
          ))}
        </div>
      )}

      <div className="rounded-2xl border border-brand-forest/10 bg-white p-6 shadow-sm">
        <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
          <div>
            <h3 className="font-serif text-lg font-medium text-brand-forest">OTA Channel Manager (iCal 2-Way Sync)</h3>
            <p className="text-xs text-brand-ink/60">Đồng bộ lịch đặt phòng với Booking.com, Airbnb, Agoda, Traveloka.</p>
          </div>
        </div>
        <div className="mb-4 grid gap-3 sm:grid-cols-[100px_140px_1fr_auto]">
          <input
            type="number"
            min={1}
            value={otaRoomId}
            onChange={(e) => setOtaRoomId(e.target.value)}
            placeholder="Room ID"
            className="rounded-xl border border-brand-forest/20 px-3 py-2 text-xs"
          />
          <select
            value={otaChannel}
            onChange={(e) => setOtaChannel(e.target.value)}
            className="rounded-xl border border-brand-forest/20 px-3 py-2 text-xs"
          >
            <option value="AIRBNB">Airbnb</option>
            <option value="BOOKING_COM">Booking.com</option>
            <option value="AGODA">Agoda</option>
            <option value="TRAVELOKA">Traveloka</option>
          </select>
          <input
            type="url"
            value={otaImportUrl}
            onChange={(e) => setOtaImportUrl(e.target.value)}
            placeholder="URL file .ics nhập từ OTA (tùy chọn)"
            className="rounded-xl border border-brand-forest/20 px-3 py-2 text-xs"
          />
          <button
            type="button"
            disabled={createOtaMutation.isPending}
            onClick={() => createOtaMutation.mutate()}
            className="rounded-full bg-brand-forest px-4 py-2 text-xs font-semibold uppercase tracking-wider text-white disabled:opacity-50"
          >
            + Kết nối kênh
          </button>
        </div>
        {otaMessage && <p className="mb-3 text-xs font-medium text-brand-forest">{otaMessage}</p>}
        {otaQuery.data && otaQuery.data.length > 0 ? (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead>
                <tr className="border-b border-brand-forest/10 text-brand-ink/60">
                  <th className="py-2 pr-3">Villa</th>
                  <th className="py-2 pr-3">Kênh OTA</th>
                  <th className="py-2 pr-3">Export .ics URL</th>
                  <th className="py-2 pr-3">Trạng thái</th>
                  <th className="py-2">Thao tác</th>
                </tr>
              </thead>
              <tbody>
                {otaQuery.data.map((c) => (
                  <tr key={c.id} className="border-b border-brand-forest/5">
                    <td className="py-2 pr-3 font-mono">#{c.roomId}</td>
                    <td className="py-2 pr-3 font-semibold text-brand-forest">{c.channelName}</td>
                    <td className="py-2 pr-3 font-mono text-[0.68rem] text-brand-ink/70">{c.exportUrl}</td>
                    <td className="py-2 pr-3">{c.syncStatus}</td>
                    <td className="py-2">
                      <button
                        type="button"
                        onClick={() => syncOtaMutation.mutate(c.id)}
                        className="rounded-full border border-brand-forest/25 px-3 py-1 text-[0.68rem] font-semibold text-brand-forest hover:bg-brand-forest hover:text-white"
                      >
                        Đồng bộ ngay
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : (
          <p className="text-xs text-brand-ink/60">Chưa có kênh OTA nào được kết nối.</p>
        )}
      </div>

      <div className="rounded-2xl border border-brand-forest/10 bg-white p-6 shadow-sm">
        <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
          <h3 className="font-serif text-lg font-medium text-brand-forest">External API Audit Logs</h3>
          <input
            type="text"
            value={providerFilter}
            onChange={(e) => setProviderFilter(e.target.value)}
            placeholder="Lọc theo provider (vd: RESEND, VNPAY, TELEGRAM)..."
            className="w-72 rounded-full border border-brand-forest/20 px-4 py-1.5 text-xs outline-none focus:border-brand-forest"
          />
        </div>
        {auditQuery.isLoading ? (
          <p className="text-sm text-brand-ink/60">Đang tải nhật ký API...</p>
        ) : !auditQuery.data || auditQuery.data.length === 0 ? (
          <p className="text-sm text-brand-ink/60">Chưa có bản ghi gọi API ngoài nào.</p>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead>
                <tr className="border-b border-brand-forest/10 text-brand-ink/60">
                  <th className="py-2 pr-4">Provider</th>
                  <th className="py-2 pr-4">Operation</th>
                  <th className="py-2 pr-4">Status</th>
                  <th className="py-2 pr-4">Ref</th>
                  <th className="py-2">Summary</th>
                </tr>
              </thead>
              <tbody>
                {auditQuery.data.map((row) => (
                  <tr key={row.id} className="border-b border-brand-forest/5">
                    <td className="py-2 pr-4 font-mono font-semibold text-brand-forest">{row.provider}</td>
                    <td className="py-2 pr-4">{row.operation}</td>
                    <td className="py-2 pr-4">
                      <span
                        className={`rounded-full px-2 py-0.5 text-[0.65rem] font-semibold ${
                          row.status === 'SUCCESS' || row.status === 'RECEIVED'
                            ? 'bg-emerald-100 text-emerald-800'
                            : 'bg-red-100 text-red-700'
                        }`}
                      >
                        {row.status}
                      </span>
                    </td>
                    <td className="py-2 pr-4 font-mono text-brand-ink/70">{row.referenceId ?? '—'}</td>
                    <td className="py-2 text-brand-ink/80">{row.summary ?? '—'}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </div>
  );
}
