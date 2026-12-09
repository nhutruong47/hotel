# Release notes — Tích hợp bên ngoài

- **Ngày**: 2026-12-08
- **Quyết định**: [ADR-0013](../adr/0013-external-integrations-hardening.md)
- **Rủi ro**: R-30..R-36 ([risk-register.md](../reports/risk-register.md))
- **Migration**: V21–V26 (chỉ thêm), rollback thủ công `db/rollback/U21..U26`

## 1. Người dùng thấy gì

| Ai | Tính năng | Điều kiện để hoạt động ở prod |
|---|---|---|
| Khách | Chọn **"Chuyển khoản · Ví"** ở checkout, rồi trả bằng VietQR, VNPay hoặc MoMo ngay ở trang xác nhận đặt phòng, hoặc sau đó ở trang chi tiết booking (`/account/bookings/{id}`). Booking chuyển `PAID` khi cổng thanh toán (IPN) hoặc SePay báo đã nhận tiền; trang tự cập nhật | Có credentials của cổng; booking đang `PENDING_PAYMENT` và còn hạn giữ chỗ. Cách nào chưa cấu hình thì không hiện; không còn cách nào thì checkout ẩn lựa chọn này |
| Khách | Nhận mã PIN mở cửa villa khi booking đã thanh toán | TTLock đã cấu hình **và** villa đã gán `smart_lock_device_id` |
| Khách / lễ tân | Xuất hóa đơn VAT điện tử; eKYC (chụp CCCD/hộ chiếu) | Có credentials nhà cung cấp; hóa đơn chỉ xuất cho booking đã thanh toán |
| Quản lý | Nhập URL iCal của Airbnb/Booking.com cho từng villa. Ngày OTA đã bán bị chặn khi khách đặt trực tiếp | URL `https` public |
| Quản lý / admin | Tab **Integrations** trong admin: trạng thái từng tích hợp, nhật ký gọi API ngoài | — |
| Mọi người | Thời tiết Đà Lạt (khung ở mục **Vị trí** trang chủ: nhiệt độ, độ ẩm, gợi ý hoạt động theo trời mưa/khô; vi/en), địa điểm gần villa, tỷ giá | API key tương ứng. Thiếu key: thời tiết dùng ước tính theo mùa và khung ghi rõ "Ước tính theo mùa", bản đồ dùng danh sách địa điểm có sẵn. API lỗi thì khung không hiện |
| Khách | Nút **"Đăng nhập bằng Google"** và **"Đăng nhập bằng Apple"** ở trang `/login` và `/register`. Lần đầu dùng sẽ tạo tài khoản khách đã xác thực email (hoặc gắn vào tài khoản khách trùng email). Khách chọn ẩn email ở Apple sẽ có tài khoản riêng với địa chỉ `@privaterelay.appleid.com` | `GOOGLE_OAUTH_CLIENT_ID` + domain khai báo trong Google Cloud Console; `APPLE_OAUTH_CLIENT_ID` (Services ID) + domain và Return URL khai báo với Apple (§5). Provider nào chưa cấu hình thì nút đó không hiện |

Tích hợp chưa cấu hình ở prod trả **503 `INTEGRATION_NOT_CONFIGURED`**. Không còn link thanh toán, PIN hay hóa đơn giả.

## 2. Những gì đã sửa so với bản tích hợp ban đầu

Chi tiết lý do ở ADR-0013. Tóm tắt:

| Mảng | Trước | Sau |
|---|---|---|
| Đăng nhập Apple/Google | Token Apple không được kiểm tra chữ ký; tự gắn vào mọi tài khoản trùng email, kể cả ADMIN | Kiểm tra chữ ký RS256 qua JWKS + `iss`/`aud`/`exp` + `email_verified`; tài khoản staff không tự gắn (409); rate limit |
| IPN VNPay/MoMo | Không so số tiền; ghi `PAID` cả khi booking đã hết hạn; MoMo lỗi 500 do CHECK DB; VNPay nhận phản hồi sai định dạng | So số tiền, khóa booking, idempotent; tiền sai/muộn được ghi nhận và gắn cờ đối soát; V26; phản hồi đúng spec VNPay/MoMo |
| Khóa thông minh | Gửi id phòng làm lockId; lỗi thì phát PIN giả; thu hồi không xóa trên khóa | lockId thật theo villa; lỗi trả 502; thu hồi xóa PIN trên khóa |
| Checkout: lựa chọn **Mock** | Hiện ở mọi môi trường, kể cả prod. Chỉ giả lập phía trình duyệt nhưng trang xác nhận ghi "Confirmed" | Chỉ hiện khi chạy `next dev` hoặc build với `NEXT_PUBLIC_ENABLE_MOCK_PAYMENT=true` (mặc định `false` trong Dockerfile, compose và CI). Trang xác nhận ghi đúng trạng thái chờ thanh toán |
| Sandbox | Luôn giả lập khi thiếu cấu hình | Chỉ giả lập ở dev/test |
| Lịch OTA | Tải URL bất kỳ (SSRF); block OTA không chặn đặt phòng; block cũ không bị xóa | Chặn URL nội bộ; block chặn đặt phòng; đồng bộ dọn block đã hủy |
| Webhook MoMo / Resend | Bị bộ lọc CSRF chặn (403) với mọi callback thật; Resend không kiểm tra thời gian | Miễn CSRF (xác thực bằng chữ ký); Resend lệch tối đa 5 phút |
| Cảnh báo vận hành | `@Async` không có tác dụng: gửi đồng bộ trên request | Executor riêng |
| Deploy | Biến môi trường tích hợp không được chuyển vào container backend | `docker-compose.yml` chuyển đủ; `.env.prod.example` có `APP_INTEGRATIONS_SANDBOX_ENABLED=false` |

## 3. API mới

| Endpoint | Quyền | Ghi chú |
|---|---|---|
| `GET /api/v1/auth/oauth/providers` | Public | `{google, apple, googleClientId}`. Client id của Google là thông tin công khai; frontend dùng nó để vẽ nút |
| `POST /api/v1/auth/oauth/google`, `/apple` | Public, rate limit chặt | Body `{idToken, fullName?}`. Lỗi: 401, 403 `ACCOUNT_DISABLED`, 409 `OAUTH_LINK_NOT_ALLOWED`, 503 `OAUTH_PROVIDER_UNAVAILABLE` |
| `GET /api/v1/payments/domestic/methods` | Đăng nhập | `{methods: [{method: VIETQR, VNPAY hoặc MOMO, sandbox}]}`: các cách trả dùng được, theo thứ tự hiển thị |
| `GET /api/v1/payments/vietqr/{bookingId}` | Chủ booking / staff | Ảnh QR chuyển khoản. Chỉ khi `PENDING_PAYMENT` (không thì 409) và hold còn hạn (không thì 422 `HOLD_EXPIRED`). Prod chưa cấu hình: 503 |
| `POST /api/v1/payments/vnpay/{bookingId}`, `/momo/{bookingId}` | Chủ booking / staff | Như VietQR. Trả URL thanh toán; link VNPay hết hạn cùng lúc với hold |
| `GET /api/v1/payments/webhook/vnpay` | Public, chữ ký HMAC-SHA512 | Phản hồi `{"RspCode","Message"}`: 00/01/02/04/97 |
| `POST /api/v1/payments/webhook/momo` | Public, chữ ký HMAC-SHA256 | 204; chữ ký sai trả 401 |
| `GET /api/v1/smartlock/booking/{id}` | Chủ booking / staff | Chỉ trả PIN `ACTIVE` |
| `POST /api/v1/smartlock/booking/{id}/provision`, `/revoke` | STAFF+ | Provision cần booking `PAID`/`CHECKED_IN` |
| `GET/POST /api/v1/compliance/bookings/{id}/einvoice`, `/ekyc` | Chủ booking / staff | eKYC nhận multipart |
| `GET /api/v1/ota/rooms/{roomId}/calendar.ics` | Public | Feed cho OTA (không có dữ liệu khách) |
| `GET/POST /api/v1/ota/calendars`, `POST /ota/calendars/{id}/sync` | MANAGER+ | URL bị kiểm tra SSRF |
| `GET /api/v1/admin/integrations/status`, `/audit-logs` | MANAGER+ | |
| `GET /api/v1/weather/dalat`, `/maps/villas/{id}/nearby`, `/currency/rates` | Public | |
| `POST /api/v1/webhooks/email/resend` | Public, chữ ký Svix | |

## 4. Migration và rollback

| Version | Thay đổi | Rollback |
|---|---|---|
| V21 | `user_oauth_identities` | `U21__oauth_identities.sql` |
| V22 | `room_external_calendars`, `external_calendar_blocks` | `U22__ota_calendar_sync.sql` |
| V23 | `rooms.smart_lock_device_id`, `booking_access_codes` | `U23__smart_lock_access.sql`: từ chối khi còn PIN TTLock `ACTIVE` (thu hồi trước) |
| V24 | `booking_einvoices`, `guest_ekyc_records` | `U24__einvoice_and_ekyc.sql`: từ chối khi còn hóa đơn thật `ISSUED` |
| V25 | `external_api_audit_logs` | `U25__integration_webhooks_log.sql` |
| V26 | `chk_payments_gateway` thêm `MOMO` | `U26__payments_allow_momo_gateway.sql`: từ chối khi còn payment `MOMO` |

Rollback chạy **theo thứ tự ngược** (U26 → U21), sau khi đã deploy lại image trước đó:

```bash
for v in 26 25 24 23 22 21; do
  docker compose exec -T db psql -U hotel_user -d hotel -v ON_ERROR_STOP=1 \
    -f - < backend/src/main/resources/db/rollback/U${v}__*.sql || break
done
```

Đã kiểm chứng trên PostgreSQL 16.6: V20 → V26 → U26..U21 → V20 → áp lại V26. Ba guard dừng đúng khi có dữ liệu.

## 5. Cấu hình khi deploy

Xem bảng đầy đủ ở [deployment-guide.md §6 — Tích hợp bên ngoài](deployment-guide.md#tích-hợp-bên-ngoài-adr-0013). Các bước tối thiểu:

1. Giữ `APP_INTEGRATIONS_SANDBOX_ENABLED=false` ở prod.
2. Điền credentials cho tích hợp nào muốn bật. Phần còn lại để trống, tính năng đó sẽ trả 503.
3. VNPay: khai báo IPN URL trong cổng merchant. MoMo: `APP_BASE_URL` phải là domain https public.
4. TTLock: gán `smart_lock_device_id` cho từng villa.
5. Turnstile: tạo widget chế độ Managed cho domain trong Cloudflare dashboard, đặt `TURNSTILE_SITE_KEY`, `TURNSTILE_SECRET_KEY`, `TURNSTILE_ENABLED=true`. Thử đăng ký một tài khoản và gửi một câu cho trợ lý AI.
6. Mở tab Integrations trong admin để xác nhận trạng thái.
7. Google: trong Google Cloud Console, OAuth client loại **Web application**, thêm `https://<domain>` vào **Authorized JavaScript origins** (dev: `http://localhost` và `http://localhost:3000`). Không cần redirect URI. Thử đăng nhập bằng một tài khoản Google khách và một email trùng tài khoản staff (phải bị từ chối).
8. Apple: tạo **Services ID**, bật Sign in with Apple, khai báo Domains = `<domain>` và Return URLs = `https://<domain>/login`. Đăng ký domain gửi email (Sign in with Apple for Email Communication) để email tới được địa chỉ ẩn `@privaterelay.appleid.com`. Thử với một Apple ID chọn "Hide My Email" và một Apple ID trùng email staff (phải bị từ chối).

## 6. Kiểm thử

| Loại | Kết quả |
|---|---|
| Unit + integration (H2), toàn bộ backend | 379 test, 0 lỗi |
| Test mới cho tích hợp | `OAuthTokenVerifierServiceTest` (7: token hợp lệ, ký bằng khóa khác, sai `aud`/`iss` hoặc hết hạn, email chưa xác thực, token Apple giả, `alg=none`/HMAC, provider chưa cấu hình), `OAuthAccountLinkingTest` (5), `GatewayPaymentReconcilerTest` (5), `DomesticPaymentIpnTest` (6), `ProviderWebhookFilterChainTest` (5, qua toàn bộ filter chain), `OutboundUrlGuardTest` (15), `OtaCalendarSyncHardeningTest` (4), `SmartLockTtlockTest` (6, TTLock giả lập bằng HTTP server), `ComplianceGuardsTest` (2), `ResendWebhookSignatureTest` (2), `BookingServiceTest.externalOccupancyBlocksTheRoom`. Nút Apple: `OAuthNonceStoreTest` (6), `OAuthNonceFilterChainTest` (3), thêm ca nonce trong `OAuthTokenVerifierServiceTest` (10) và `OAuthAccountLinkingTest` (9). Turnstile: `TurnstileServiceTest` (6), `CaptchaFilterChainTest` (5). Panel thanh toán trong nước: `DomesticPaymentCheckoutTest` (8). Hạn link MoMo: `MomoOrderExpiryTest` (5, MoMo giả lập bằng HTTP server) |
| PostgreSQL 16.6 thật | 17 IT pass, gồm `PostgresMigrationIT` (V1→V26 + Hibernate validate) và `GatewayIpnPostgresIT` (MoMo xác nhận / trùng / sai số tiền) |
| Kiến trúc | `ApiContractArchitectureTest`: handler cổng thanh toán phải có `@GatewayCallback` kèm lý do |
| Frontend | `tsc`, `vitest` (61, gồm `googleIdentity.test.ts`, `appleIdentity.test.ts`, `authFlow.test.ts`, `turnstile.test.ts`, `domesticPayment.test.ts` và `dalatWeather.test.ts`), `eslint`, `next build`; smoke test Chromium cho nút Google, nút Apple, widget Turnstile, `DomesticPaymentPanel` và khung thời tiết trang chủ (ADR-0013, các phần bổ sung) |

**Chưa kiểm thử với hệ thống thật**: sandbox VNPay/MoMo, khóa TTLock vật lý, nhà cung cấp hóa đơn điện tử và eKYC, token Google/Apple thật (Apple cần Services ID và domain https thật). Cần chạy ở staging trước khi bật ở prod.

## 7. Hạn chế đã biết và việc tiếp theo

- Link MoMo hết hạn theo hold qua `orderExpireTime`. Chưa đọc được giới hạn tối thiểu MoMo chấp nhận (trang tài liệu MoMo lỗi chứng chỉ/403 lúc làm). Nếu ở sandbox MoMo từ chối thời hạn ngắn (audit `MOMO create_payment FAILED`), tăng `MOMO_MIN_EXPIRE_MINUTES` (vd. 10).
- PostHog phía frontend chưa nhận key trong Docker build (Dockerfile chưa có `ARG NEXT_PUBLIC_POSTHOG_*`). Trước khi bật cần quyết định về đồng ý cookie/analytics.
- Token Google chưa gắn `nonce` (R-30; token Apple đã có từ 2026-12-08). SSRF tồn dư do DNS rebinding (R-33). Overbooking OTA trong chu kỳ đồng bộ (R-34).
- Đổi ngày booking không cập nhật hạn PIN (R-35): lễ tân thu hồi và cấp lại.
- `guest_ekyc_records` chứa họ tên, ngày sinh, quốc tịch của khách nhưng chưa có chính sách lưu trữ/xóa. Cần bổ sung vào bảng retention ở [database-design.md](../architecture/database-design.md).
- `S3MediaStorageService` trả key/URL khác định dạng local storage. Kiểm tra ở staging trước khi bật `STORAGE_PROVIDER=s3`.
