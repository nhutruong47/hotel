# ADR-0013: Quy tắc an toàn cho tích hợp bên ngoài (OAuth, VNPay/MoMo, khóa thông minh, OTA iCal, hóa đơn điện tử/eKYC)

- **Status**: Accepted
- **Date**: 2026-12-08
- **Liên quan**: [ADR-0005](0005-session-auth-spring-session-redis.md), [ADR-0009](0009-business-policy-decisions.md) (Q4: đối soát tay, không auto-refund), [ADR-0010](0010-p2-schema-hardening-scope.md), [integrations-release-notes.md](../operations/integrations-release-notes.md), rủi ro R-30..R-36

## Context

Gói `com.hsf.hotel.integration` (Phase 1–3) thêm khoảng 20 tích hợp: lưu trữ S3, email Resend, Turnstile, Sentry, đăng nhập Google/Apple, VietQR/VNPay/MoMo, Zalo ZNS/SMS, bản đồ, tỷ giá, PostHog, đồng bộ lịch OTA (iCal), khóa thông minh TTLock, hóa đơn điện tử, eKYC, thời tiết, cảnh báo vận hành. Kèm theo là các migration V21–V25.

Bản review trước khi merge (bản chụp 2026-12-08 14:10) tìm ra các lỗi chặn merge:

| # | Lỗi | Hậu quả |
|---|---|---|
| 1 | Apple `id_token` chỉ được base64-decode, **không kiểm tra chữ ký**. Google dùng endpoint `tokeninfo`, không kiểm tra `iss`/`email_verified` | Ai cũng tự ký được token Apple mang email bất kỳ |
| 2 | Đăng nhập OAuth **tự gắn vào tài khoản có sẵn theo email**, kể cả ADMIN | Từ lỗi 1 → chiếm quyền admin chỉ bằng một request |
| 3 | IPN VNPay/MoMo **không so số tiền**, ghi `PAID` cả khi booking đã hết hạn hay đã hủy | Trả 1.000đ vẫn xác nhận booking 10 triệu |
| 4 | MoMo ghi `payments.gateway = 'MOMO'`, bị CHECK `chk_payments_gateway` (V17) từ chối | Mọi IPN MoMo lỗi 500; khách trả tiền nhưng booking không được xác nhận |
| 5 | VNPay IPN trả `{RspCode}` bọc trong envelope `ApiResponse` | VNPay không đọc được phản hồi nên gửi lại liên tục, đối soát sai |
| 6 | TTLock gửi **id phòng** làm `lockId`; khi gọi lỗi thì tạo "PIN dự phòng" không tồn tại trên khóa; thu hồi PIN không xóa trên khóa | Khách nhận PIN không mở được cửa; PIN cũ vẫn mở cửa sau check-out |
| 7 | Khi chưa cấu hình, các tích hợp tự **giả lập** (link thanh toán giả, PIN giả, hóa đơn giả) kể cả ở prod | Khách và lễ tân thấy dữ liệu giả như thật |
| 8 | Đồng bộ OTA tải **URL tùy ý** do staff nhập (SSRF tới `169.254.169.254`, mạng nội bộ). Block từ OTA **không được kiểm tra** khi khách đặt phòng; block cũ không bao giờ bị xóa | Lộ metadata cloud; overbooking với Airbnb/Booking.com |
| 9 | Webhook Resend không kiểm tra timestamp | Replay webhook cũ |
| 10 | `OpsAlertService` dùng `@Async`, nhưng app không có `@EnableAsync` | Gửi Telegram/Slack chạy đồng bộ trên thread request (chậm hoặc treo request) |
| 11 | Webhook MoMo và Resend được mở trong `SecurityConfig` nhưng **không được miễn CSRF** (`CsrfCookieFilter`) | Mọi callback thật bị 403: MoMo không bao giờ xác nhận được booking |

## Problem

Cần sửa các lỗi trên mà giữ được tính năng. Cần đặt ra quy tắc chung cho mọi tích hợp sau này: xác thực đầu vào từ bên ngoài, đối soát tiền, hành vi khi chưa cấu hình, và gọi ra URL do người dùng nhập.

## Options Considered

| Vấn đề | Option | Ưu | Nhược |
|---|---|---|---|
| Xác thực `id_token` | A. Gọi `tokeninfo` / userinfo của provider | Ít code | Mỗi lần đăng nhập một request mạng; Google khuyến cáo không dùng ở prod; Apple không có endpoint này |
| | B. **Tự kiểm tra chữ ký JWS bằng JWKS** (Nimbus JOSE JWT, khóa được cache) | Chuẩn OIDC; dùng được cho cả Google và Apple; hoạt động offline khi khóa đã cache | Thêm dependency `nimbus-jose-jwt` |
| | C. Spring Security OAuth2 Client (redirect flow) | Đầy đủ | Đổi cả luồng đăng nhập FE (đang dùng Google Identity Services trả `id_token`), quá rộng cho thay đổi này |
| Gắn tài khoản | A. Tự gắn theo email cho mọi role | Tiện | Lỗi 2 |
| | B. **Chỉ tự gắn cho USER; staff phải đăng nhập bằng mật khẩu** | Chặn chiếm quyền staff | Staff không dùng được Google/Apple (chấp nhận) |
| | C. Không bao giờ tự gắn; bắt xác nhận qua email | An toàn nhất | Cần thêm luồng email; khách đã đăng ký sẽ không đăng nhập được bằng Google |
| IPN sai số tiền / muộn | A. Từ chối IPN | Đơn giản | Tiền đã bị trừ thật mà hệ thống không ghi lại |
| | B. **Ghi nhận và gắn cờ đối soát (`recordUnappliedTransfer`), không xác nhận booking** | Giống SePay (ADR-0009 Q4); không mất dấu tiền | Lễ tân phải xử lý tay |
| Khi chưa cấu hình | A. Luôn giả lập | Demo dễ | Lỗi 7 |
| | B. **Giả lập chỉ khi `app.integrations.sandbox-enabled=true` (mặc định ở dev/test); prod trả 503** | Dev vẫn demo được; prod không bao giờ ra dữ liệu giả | Prod phải cấu hình đủ mới dùng được tính năng |

## Decision

Chọn **B** cho cả bốn vấn đề, cụ thể như sau.

**1. OAuth** (`OAuthTokenVerifierService`, `OAuthAuthApi`):
- Kiểm tra chữ ký **RS256** bằng JWKS của provider (`app.oauth.google.jwks-url`, `app.oauth.apple.jwks-url`). Claims bắt buộc: `iss`, `sub`, `aud`, `exp`, `iat`. `aud` phải bằng client id. `iss` phải thuộc danh sách của provider.
- Token `alg=none` hoặc HMAC bị từ chối.
- Phải có `email` và `email_verified = true`, nếu không trả 401 `OAUTH_EMAIL_NOT_VERIFIED`.
- Không tải được JWKS → 503 `OAUTH_PROVIDER_UNAVAILABLE`. Mọi lỗi token khác → 401, không lộ chi tiết lỗi.
- Quy tắc gắn tài khoản:
  1. Identity `(provider, sub)` đã gắn → đăng nhập vào user đó.
  2. Email trùng **USER** → gắn. Nếu tài khoản đó chưa xác thực email thì **đổi mật khẩu ngẫu nhiên** trước khi gắn. Người đã đăng ký trước bằng email của nạn nhân (pre-hijack) không còn đăng nhập được bằng mật khẩu.
  3. Email trùng **STAFF/MANAGER/ADMIN** → 409 `OAUTH_LINK_NOT_ALLOWED`, kèm audit log.
  4. Tài khoản bị khóa → 403 `ACCOUNT_DISABLED`.
  5. Chưa có tài khoản → tạo USER mới, `emailVerified = true`, mật khẩu ngẫu nhiên.
- Tạo session giống `AuthApi`: đổi session id (chống session fixation), lưu `user` vào session.
- Rate limit chặt cho `POST /auth/oauth/google|apple`, giống `/auth/login`.

**2. IPN VNPay/MoMo** (`GatewayPaymentReconciler`, `DomesticPaymentApi`):
- Mọi IPN đi qua cùng một hàm `reconcile` trong một transaction. Booking được khóa bằng `findByIdForUpdate`. Thứ tự xử lý:

  | Điều kiện | Kết quả | VNPay `RspCode` |
  |---|---|---|
  | Không tìm thấy booking | `BOOKING_NOT_FOUND` | `01` |
  | `transaction_ref` đã có | `DUPLICATE` (không ghi gì) | `02` |
  | Số tiền ≤ 0 hoặc không parse được | `INVALID_AMOUNT` | `04` |
  | Số tiền ≠ `total_price` | Ghi payment gắn cờ đối soát + cảnh báo `<GW>_MISMATCH` → `AMOUNT_MISMATCH` | `04` |
  | Booking không còn `PENDING_PAYMENT` | Ghi payment gắn cờ + cảnh báo `<GW>_LATE_PAYMENT` → `NOT_PAYABLE` | `02` |
  | Hợp lệ | Ghi payment `PAID`, `confirmPayment` → `CONFIRMED` | `00` |

- Chữ ký sai: VNPay trả `97`, MoMo trả 401. Giao dịch không thành công (`vnp_ResponseCode`/`vnp_TransactionStatus` khác `00`): VNPay trả `00` (đã nhận), không ghi gì.
- `transaction_ref` = `VNPAY-<vnp_TransactionNo>` / `MOMO-<transId>`. Ràng buộc UNIQUE sẵn có bảo đảm idempotent.
- So sánh chữ ký bằng `MessageDigest.isEqual` (constant-time).
- Response đúng contract của cổng thanh toán: VNPay `{"RspCode","Message"}` ở top-level, MoMo HTTP 204. Hai handler này đánh dấu `@GatewayCallback`, nên được miễn kiểm tra envelope trong `ApiContractArchitectureTest`; thiếu lý do thì test fail.
- Tạo link thanh toán chỉ cho chủ booking hoặc staff, và chỉ khi booking đang `PENDING_PAYMENT`.
- **V26** thêm `MOMO` vào `chk_payments_gateway`.

**3. Sandbox** (`IntegrationSandboxPolicy`):
- `app.integrations.sandbox-enabled`: mặc định `true` ở dev/test, `false` trong `application-prod.properties` (env `APP_INTEGRATIONS_SANDBOX_ENABLED`).
- Khi tắt, tích hợp chưa cấu hình trả **503 `INTEGRATION_NOT_CONFIGURED`** thay vì giả lập. Áp dụng cho: tạo link VNPay/MoMo, cấp PIN khóa thông minh, xuất hóa đơn điện tử, eKYC.
- Kiểm tra đặt ở caller, không đặt trong fallback của `@CircuitBreaker` (fallback bắt mọi exception). Fallback chỉ được ném lại `ApiException`.

**4. Gọi ra URL do người dùng nhập** (`OutboundUrlGuard`):
- Chỉ `https`, không có userinfo.
- Mọi địa chỉ DNS trả về phải là IP public. Bị chặn: loopback, link-local (gồm metadata `169.254.169.254`), private, CGNAT `100.64/10`, `0/8`, `192.0.0/24`, `198.18/15`, multicast, `≥ 240/4`, `fc00::/7`, `2001:db8::/32`, và IPv4-mapped IPv6 (kiểm tra lại như IPv4).
- Kiểm tra cả khi lưu URL lẫn **trước mỗi lần tải**. WebClient không follow redirect. Body tối đa 2 MB và phải bắt đầu bằng `BEGIN:VCALENDAR`.

**5. Lịch OTA** (`OtaCalendarSyncService`):
- Cài `ExternalOccupancyCheck`: `BookingService.isRoomAvailable` từ chối ngày đã bị OTA chặn.
- Mỗi lần đồng bộ, block không còn trong feed bị xóa. Event có `UID` bắt đầu bằng `nhuvillas-booking-` (lịch của chính mình, OTA gửi ngược lại) bị bỏ qua. Event có `DTEND ≤ DTSTART` tính là 1 đêm.

**6. Khóa thông minh** (`SmartLockService`):
- Khóa của villa lấy từ cột mới `rooms.smart_lock_device_id` (V23). Villa chưa gán khóa → 409 `SMARTLOCK_DEVICE_MISSING`.
- TTLock trả `errcode ≠ 0`, không có `keyboardPwdId`, hoặc lỗi mạng → 502 `SMARTLOCK_UNAVAILABLE`. **Không bao giờ tạo PIN giả.**
- Chỉ cấp PIN khi booking `PAID` hoặc `CHECKED_IN`. API khách chỉ trả PIN `ACTIVE`.
- Thu hồi gọi `/v3/keyboardPwd/delete` trên khóa. Xóa thất bại thì PIN giữ `ACTIVE`, để lễ tân thấy và xử lý.

**7. Khác**:
- Hóa đơn điện tử chỉ xuất cho booking `PAID`, `CHECKED_IN`, `CHECKED_OUT` hoặc `COMPLETED`.
- Webhook Resend chỉ nhận chữ ký có timestamp lệch tối đa 300 giây.
- Mọi webhook POST công khai phải có trong `CsrfCookieFilter.CSRF_EXEMPT_PATHS`. `ProviderWebhookFilterChainTest` gửi request qua toàn bộ filter chain để kiểm tra.
- `OpsAlertService` gửi qua một executor riêng (một thread daemon), không chặn request.

**Migration và rollback**: V21–V26 đều chỉ thêm (additive). Script rollback thủ công nằm ở `db/rollback/U21..U26`. Các script tự từ chối khi rollback sẽ làm mất dấu vết tiền hoặc để lại cửa còn mở:
- U26 từ chối khi còn payment `MOMO`;
- U24 từ chối khi còn hóa đơn thật `ISSUED`;
- U23 từ chối khi còn PIN TTLock `ACTIVE`.

## Consequences

- Không còn đường chiếm tài khoản bằng token tự ký. Staff đăng nhập bằng mật khẩu như trước.
- Tiền vào sai số tiền hoặc vào muộn không bao giờ tự xác nhận booking, nhưng luôn được ghi lại và có cảnh báo. Lễ tân xử lý ở màn đối soát hiện có (ADR-0009).
- Ở prod, tính năng chưa có credentials sẽ **trả 503** thay vì chạy giả. Phải cấu hình đủ env (xem deployment guide §6) trước khi bật trên UI.
- TTLock cần gán `rooms.smart_lock_device_id` cho từng villa trước khi dùng.
- Booking từ OTA chặn được đặt trùng ngay sau lần đồng bộ kế tiếp (mặc định 15 phút).
- Thêm dependency `com.nimbusds:nimbus-jose-jwt:9.37.3` (đã có bản vá CVE-2023-52428).

## Trade-offs và rủi ro còn lại

- **DNS rebinding**: URL được kiểm tra trước khi tải, nhưng Reactor Netty phân giải DNS lại khi kết nối. Kẻ kiểm soát DNS có thể đổi IP giữa hai lần phân giải (R-33). Chỉ staff mới tạo được lịch OTA, nên chấp nhận được. Muốn chặn hẳn cần custom resolver trả đúng IP đã kiểm tra.
- **Apple `nonce`**: đã kiểm tra từ 2026-12-08 (phần bổ sung về nút Apple bên dưới). Token **Google** chưa gắn nonce: token Google bị lộ vẫn dùng lại được tới khi hết hạn, khoảng 1 giờ (R-30).
- **Cửa sổ overbooking OTA** bằng chu kỳ đồng bộ. iCal không có push (R-34).
- UID event chỉ duy nhất trong một lịch. Hai lịch dùng trùng UID sẽ ghi đè block của nhau (hiếm gặp với Airbnb/Booking.com).
- `modifyBooking` đổi ngày **không** cập nhật thời hạn PIN đã cấp. Lễ tân phải thu hồi rồi cấp lại (R-35).
- Turnstile **fail-open** khi không gọi được Cloudflare (lỗi mạng, timeout), để không chặn đăng ký. Rate limit vẫn còn tác dụng.
- `calendar.ics` export là public (OTA cần đọc). Nó chỉ chứa mã booking, ngày và số villa, không có dữ liệu khách, nhưng lộ lịch lấp đầy. Có thể thêm token bí mật vào URL sau (R-36).
- `S3MediaStorageService` trả key/URL khác định dạng URL của local storage. Chỉ bật `STORAGE_PROVIDER=s3` sau khi kiểm tra ảnh hiển thị đúng.

## Bổ sung 2026-12-08: nút "Đăng nhập bằng Google" ở frontend

**Bối cảnh**: backend đã có `POST /auth/oauth/google` nhưng frontend chưa có nút.

| Vấn đề | Chọn | Lý do / phương án bỏ |
|---|---|---|
| Luồng | Google Identity Services, **popup mode**: Google trả ID token cho callback, frontend gửi nguyên token cho backend kiểm tra (mục 1) | Redirect mode (`login_uri`) cần thêm endpoint nhận form POST từ Google kèm CSRF riêng (`g_csrf_token`). One Tap tự bật lên bị bỏ vì làm phiền khách |
| Client id | Backend trả `googleClientId` trong `GET /auth/oauth/providers` | Build arg `NEXT_PUBLIC_GOOGLE_CLIENT_ID` buộc build lại frontend và giữ hai biến đồng bộ. Client id là thông tin công khai (khác client secret) |
| Hiển thị | Chỉ hiện khi backend báo đã cấu hình **và** script Google tải được; lỗi thì ẩn, form mật khẩu vẫn dùng được | — |
| Sau đăng nhập | Dùng chung bước với đăng nhập mật khẩu (`useCompleteSignIn`). `?redirect=` chỉ nhận đường dẫn cùng site: chặn cả `//host` và `/\host` | Trước đây chỉ chặn `//host` |
| COOP | nginx đổi `Cross-Origin-Opener-Policy` từ `same-origin` sang `same-origin-allow-popups` | Với `same-origin`, popup Google không gửi được kết quả về trang. Trang vẫn được cô lập khỏi cửa sổ cross-origin đã mở nó; popup do chính trang mở (Google, Stripe) giữ được `window.opener` |

CSP (đang report-only) thêm `https://accounts.google.com/gsi/` cho script, style, connect, frame.

**Cấu hình**: Google Cloud Console → OAuth client loại *Web application*, *Authorized JavaScript origins* = `https://<domain>` (dev: `http://localhost`, `http://localhost:3000`). Không cần redirect URI.

**Kiểm thử**: `googleIdentity.test.ts` (nạp script một lần, thử lại sau lỗi, khởi tạo một lần, popup mode, không auto sign-in), `authFlow.test.ts` (redirect chỉ cùng site, thông báo lỗi theo mã), `OAuthAccountLinkingTest` (`/providers` trả client id). Smoke test trên Chromium với backend giả:
- nút thật của Google hiển thị ở `/login` và `/register` (tiếng Việt);
- với script Google giả lập: ID token tới backend kèm header CSRF, tài khoản nhân viên bị từ chối kèm thông báo rõ, khách được chuyển tới `/account`, `?redirect=//evil.example` bị bỏ qua.

**Chưa thử với tài khoản Google thật**: cần chạy ở staging với client id thật và domain đã khai báo.

## Bổ sung 2026-12-08: nút "Đăng nhập bằng Apple" ở frontend

**Bối cảnh**: backend đã có `POST /auth/oauth/apple` nhưng frontend chưa có nút, và token Apple chưa được gắn `nonce` (mục rủi ro tồn dư ở trên).

| Vấn đề | Chọn | Lý do / phương án bỏ |
|---|---|---|
| Luồng | Sign in with Apple JS, **popup mode** (`usePopup: true`): `AppleID.auth.signIn()` trả ID token, frontend gửi token và họ tên cho backend kiểm tra (mục 1) | Redirect mode (`response_mode=form_post`) cần endpoint nhận form POST cross-site từ Apple, không mang được cookie CSRF của trang |
| Chống dùng lại token | `POST /auth/oauth/nonce` cấp **nonce dùng một lần** lưu trong HTTP session (32 byte ngẫu nhiên, hạn 10 phút, tối đa 3 nonce chờ). Apple chép nonce vào claim `nonce`. Backend chỉ nhận token có nonce do chính session đó cấp (dạng gốc hoặc SHA-256 hex) rồi xóa nonce. Sai hoặc thiếu: **401 `OAUTH_NONCE_INVALID`** | Nonce ký HMAC không lưu trạng thái thì không thu hồi được sau một lần dùng. Nonce chỉ sinh ở frontend thì backend không đối chiếu được nên không chặn được replay |
| Thời điểm lấy nonce | Lấy nonce và gọi `AppleID.auth.init` **trước** khi bấm. Khi bấm, `signIn()` chạy đồng bộ trong handler | Safari chặn popup mở sau một `await`. Sau mỗi lần thử (kể cả hủy) và sau 9 phút trên trang đang hiển thị, nút tự lấy nonce mới |
| `state` | Chuỗi ngẫu nhiên 128 bit cho mỗi lần thử, so lại khi Apple trả về. Lệch thì không gửi token | — |
| Nút | Tự vẽ theo Human Interface Guidelines của Apple (nền trắng, viền đen, logo Apple), cùng kích thước với nút Google; chữ "Đăng nhập/Đăng ký bằng Apple" hoặc "Sign in/up with Apple" | Nút do script Apple vẽ đổi ngôn ngữ bằng cách nạp script khác theo locale, và kích thước không khớp nút Google |
| Họ tên | Apple chỉ gửi họ tên ở **lần ủy quyền đầu tiên**. Frontend gửi `fullName`; giao diện tiếng Việt ghép họ trước tên ("Nguyễn Văn An") | Nếu lần đầu thất bại (mạng lỗi), họ tên không được gửi lại: tài khoản lấy email làm tên, khách sửa trong hồ sơ |
| Email ẩn | Khách chọn "Hide My Email" thì tài khoản mới mang địa chỉ `@privaterelay.appleid.com` và **không** gắn vào tài khoản sẵn có dùng email thật | Đúng ý khách: họ đã chọn không lộ email. Email từ Nhu Villas chỉ tới được hộp thư relay khi domain gửi đã đăng ký với Apple (xem hướng dẫn triển khai) |
| Return URL | `https://<domain>/login` cho cả trang đăng nhập và đăng ký | Popup mode không chuyển hướng tới URL này, nhưng Apple vẫn bắt URL phải nằm trong danh sách Return URL của Services ID |
| Rate limit | `/auth/oauth/nonce` dùng giới hạn thường | Trang đăng nhập gọi nó mỗi lần mở. Bước đổi token (`/auth/oauth/apple`) vẫn ở nhóm giới hạn chặt |

`GET /auth/oauth/providers` trả thêm `appleClientId` (Services ID, công khai). Endpoint nonce tạo session ẩn danh, và chỉ khi Apple đã cấu hình. Session id vẫn được đổi khi đăng nhập thành công, như trước. Nút Google và Apple cùng nằm trong `SocialSignIn`: provider nào không cấu hình hoặc không tải được script thì ẩn riêng nút đó; cả hai cùng ẩn thì bỏ luôn dòng "hoặc".

CSP (đang report-only) thêm `https://appleid.cdn-apple.com` (script) và `https://appleid.apple.com` (connect, frame).

**Cấu hình**: Apple Developer → Certificates, Identifiers & Profiles → Identifiers → **Services IDs** → bật Sign in with Apple → Configure: chọn App ID chính, Domains = `<domain>`, Return URLs = `https://<domain>/login`. Đặt `APPLE_OAUTH_CLIENT_ID` = identifier của Services ID. Apple không nhận `localhost`: muốn thử ở máy dev cần domain https (tunnel).

**Kiểm thử**:
- Backend: `OAuthNonceStoreTest` (6: dùng một lần, chỉ trong session đã cấp, dạng SHA-256, hết hạn sau 10 phút, giữ 3 nonce mới nhất, đầu vào rỗng), `OAuthTokenVerifierServiceTest` (nonce lạ hoặc thiếu → `OAUTH_NONCE_INVALID`), `OAuthAccountLinkingTest` (nonce của trình duyệt khác bị từ chối, dùng lần hai bị từ chối, `/nonce` trả 503 khi Apple tắt), `OAuthNonceFilterChainTest` (3, qua toàn bộ filter chain: cần CSRF, `Cache-Control: no-store`, nonce nằm trong đúng session).
- Frontend: `appleIdentity.test.ts` (8), `authFlow.test.ts` (thông báo lỗi theo provider, Return URL).
- Smoke test Chromium với backend giả:
  - script Apple thật tải được, nút sẵn sàng ở `/login` và `/register`, thẳng hàng với nút Google thật (cùng rộng 400 px);
  - với script Apple giả lập: `init` đúng tham số và nonce do backend cấp, popup mở ngay trong cú click, hủy popup không báo lỗi, popup bị chặn có hướng dẫn, `state` lệch bị bỏ, tài khoản nhân viên bị từ chối, nonce dùng lại bị 401, lần đầu đăng nhập gửi họ tên và tới `/account` (`?redirect=//evil.example` bị bỏ qua), nonce tự làm mới sau 9 phút.

**Chưa thử với Apple ID thật**: cần Services ID thật và domain https đã khai báo, chạy ở staging.

## Bổ sung 2026-12-08: widget Cloudflare Turnstile ở frontend

**Bối cảnh**: backend đã kiểm tra token Turnstile cho hai endpoint gắn `@RequireCaptcha` (`POST /auth/register`, `POST /ai/recommend`), nhưng frontend chưa gửi token. Bật `TURNSTILE_ENABLED` khi đó làm mọi lượt đăng ký bị 403 (R-32).

| Vấn đề | Chọn | Lý do / phương án bỏ |
|---|---|---|
| Khi nào backend bắt token | Chỉ khi có đủ `TURNSTILE_ENABLED=true`, `TURNSTILE_SECRET_KEY` **và** `TURNSTILE_SITE_KEY`. Thiếu một biến thì log cảnh báo và không kiểm tra | Tránh tình huống backend đòi token mà trình duyệt không có site key để tạo |
| Site key | Backend trả qua `GET /api/v1/captcha/config` (`{enabled, siteKey}`, công khai) | Build arg `NEXT_PUBLIC_TURNSTILE_SITE_KEY` buộc build lại frontend và phải giữ hai nơi đồng bộ. Site key là công khai, secret key thì không |
| Hiển thị | `appearance: 'interaction-only'`: phần lớn khách không thấy gì. Khách bị Cloudflare nghi ngờ mới thấy ô "Xác minh bạn là con người" ngay trên nút gửi. Ngôn ngữ theo giao diện (vi/en) | Widget luôn hiện làm rối form. Chế độ `execute` lúc bấm gửi làm mỗi lần gửi chậm thêm một vòng xác minh |
| Token dùng một lần | Mỗi token chỉ gắn vào một request (header `X-Captcha-Token`). Sau mỗi lần dùng, widget được reset để tạo sẵn token kế tiếp. Request đến trước khi có token thì chờ, tối đa 60 giây | Chat AI gửi nhiều tin liên tiếp, mỗi tin cần token mới |
| Gắn token với hành động | Widget gửi `action` (`register` / `ai_recommend`). Backend từ chối token Cloudflare xác nhận cho action khác. Token từ key test của Cloudflare không có `action` nên được chấp nhận | Token tạo cho chat AI không dùng được để đăng ký |
| Lỗi | 403 mang mã **`CAPTCHA_INVALID`** (trước là `FORBIDDEN` chung). Frontend báo riêng ba trường hợp: Cloudflare từ chối token, script Cloudflare không tải được (thường do trình chặn quảng cáo), khách chưa hoàn tất ô xác minh | — |
| Nạp script | Trang đăng ký: khi mở trang. Chat AI: chỉ khi khách mở khung chat | Chat AI có trên mọi trang, không nên tải script Cloudflare cho mọi lượt xem |
| IP gửi Cloudflare | Lấy qua `ClientIpResolver` (theo `X-Forwarded-For` từ proxy tin cậy) | `getRemoteAddr()` sau nginx chỉ là IP của nginx |

Token rỗng hoặc dài hơn 2048 ký tự bị từ chối mà không gọi Cloudflare và không ghi audit, để request rác không thành ghi DB. Khi phát hiện secret là secret test công khai của Cloudflare, backend log cảnh báo lúc khởi động.

**Đánh đổi**: khi trình chặn quảng cáo chặn `challenges.cloudflare.com`, khách đó không đăng ký được bằng form mật khẩu (vẫn đăng nhập được bằng Google/Apple). Backend không phân biệt được bot với trình duyệt bị chặn script, nên frontend chỉ hướng dẫn khách tắt trình chặn. Fail-open khi chính Cloudflare lỗi vẫn giữ như cũ.

CSP (đang report-only) thêm `https://challenges.cloudflare.com` cho script, connect, frame.

**Cấu hình**: Cloudflare dashboard → Turnstile → Add widget, chế độ **Managed**, Hostnames = `<domain>` (thêm `localhost` nếu thử ở máy dev). Đặt `TURNSTILE_SITE_KEY`, `TURNSTILE_SECRET_KEY`, `TURNSTILE_ENABLED=true` cho backend. Có thể thử bằng cặp key test công khai của Cloudflare: site key `1x00000000000000000000AA` với secret `1x0000000000000000000000000000000AA`.

**Kiểm thử**:
- Backend: `TurnstileServiceTest` (6, Cloudflare giả lập bằng HTTP server: chỉ bật khi đủ ba biến, gửi secret và IP khách, từ chối token của action khác, nhận kết quả key test không có action, từ chối token rỗng hoặc quá dài mà không gọi Cloudflare, `/captcha/config`), `CaptchaFilterChainTest` (5, qua toàn bộ filter chain: config công khai, đăng ký thiếu token hoặc sai action bị 403 `CAPTCHA_INVALID`, token đúng đi qua, chat AI cũng cần token).
- Frontend: `turnstile.test.ts` (8: nạp script, token chỉ dùng một lần, chờ token, hết hạn, lỗi tải script, thông báo).
- Smoke test Chromium với **script Turnstile thật** và key test của Cloudflare, backend giả:
  - đăng ký: widget vô hình, không thêm khoảng trống, token tới backend kèm CSRF;
  - token bị từ chối thì báo lỗi, bấm lại lấy token mới và thành công;
  - key buộc tương tác (`3x…`) hiện ô xác minh tiếng Việt trong form;
  - chặn `challenges.cloudflare.com` thì báo lỗi rõ và không gửi request;
  - Turnstile tắt thì không tải script Cloudflare và không gửi header;
  - chat AI chỉ tải script khi mở khung chat, hai tin liên tiếp đều có token, token bị từ chối thì báo trong khung chat.
- Gọi `siteverify` thật của Cloudflare bằng secret test: kết quả có `success`, `hostname` nhưng không có `action`. Đây là căn cứ cho quy tắc chấp nhận action rỗng.

**Chưa thử với site key thật**: cần widget thật trên domain prod hoặc staging.

## Bổ sung 2026-12-08: `DomesticPaymentPanel` trên trang booking

**Bối cảnh**: backend đã có VietQR, VNPay và MoMo, nhưng khách không có chỗ nào để dùng: `DomesticPaymentPanel` chưa được gắn vào trang nào. Lựa chọn "Bank Transfer" ở checkout lại hiện một số tài khoản viết cứng (`1234567890`, Vietcombank) không phải của khách sạn. Ngoài ra:
- `GET /payments/vietqr/{id}` không qua `IntegrationSandboxPolicy`, nên ở prod chưa cấu hình vẫn trả QR tới tài khoản `0000000000`.
- Link VNPay sống 15 phút kể từ lúc tạo, có thể quá hạn giữ chỗ (`app.booking.hold-minutes`, mặc định 15).

| Vấn đề | Chọn | Lý do / phương án bỏ |
|---|---|---|
| Đặt panel ở đâu | Trang `/booking/success` (ngay sau khi tạo booking) và trang `/account/bookings/{id}`, chỉ khi booking đang `PENDING_PAYMENT` | Đặt trong checkout thì phải tạo booking trước khi khách bấm xác nhận. Trang chi tiết cho khách trả tiếp nếu đã rời trang |
| Lựa chọn ở checkout | "Bank Transfer" đổi thành **"Chuyển khoản · Ví"**, kèm tên các cách trả đang dùng được (vd. `VietQR · VNPay · MoMo`). Bỏ số tài khoản giả | Giữ giá trị `bank-transfer` gửi backend; backend không dùng trường này |
| Biết cách nào dùng được | `GET /api/v1/payments/domestic/methods` (đăng nhập; `Cache-Control: no-store`) trả `{methods: [{method, sandbox}]}`. Một cách được liệt kê khi đã cấu hình, hoặc khi sandbox bật (`sandbox: true`, panel ghi rõ "chế độ thử nghiệm"). Không còn cách nào thì checkout ẩn lựa chọn và panel không hiện | Để khách bấm rồi mới nhận 503 thì tệ hơn. Đọc `/admin/integrations/status` thì cần quyền MANAGER |
| VietQR khi chưa cấu hình | Qua `requireConfiguredOrSandbox` như VNPay/MoMo: prod trả 503 `INTEGRATION_NOT_CONFIGURED` | Không phát QR tới tài khoản giả |
| Hold đã hết nhưng job dọn chưa chạy | VietQR/VNPay/MoMo trả 422 `HOLD_EXPIRED` (cùng mã với `modifyBooking`). Panel báo "Thời gian giữ chỗ đã hết" và tải lại booking | Tiền trả sau khi hold hết vẫn được `GatewayPaymentReconciler` ghi nhận để hoàn, nhưng không nên mời khách trả |
| Hạn link VNPay | `vnp_ExpireDate` = sớm hơn giữa 15 phút và `holdExpiresAt` | Trả muộn vẫn bị chặn ở reconciler |
| Hạn link MoMo (bổ sung 2026-12-09) | Gửi `orderExpireTime` = số phút hold còn lại, làm tròn xuống, tối thiểu `app.payment.momo.min-expire-minutes` (mặc định 1), tối đa 1440. Booking không có hạn giữ chỗ thì không gửi (MoMo dùng mặc định). Trường này không nằm trong chuỗi ký. MoMo từ chối tạo giao dịch (`resultCode` khác 0) thì ghi audit `FAILED` kèm mã, trả không có link (frontend báo cổng không trả liên kết), không tính là sự cố cho circuit breaker | Không có `orderExpireTime`, link MoMo sống theo mặc định của MoMo, lâu hơn hold 15 phút. Tên, đơn vị phút và việc nằm ngoài chuỗi ký được đối chiếu với mã mẫu chính thức `momo-wallet/payment` và nhiều tích hợp công khai; trang tài liệu MoMo lỗi chứng chỉ/403 nên chưa đọc được giới hạn tối thiểu (một nguồn ghi 10–1440). Vì vậy để mức sàn là cấu hình. Trước đây phản hồi lỗi của MoMo vẫn được ghi audit `SUCCESS` |
| IP gửi VNPay | `ClientIpResolver` | `getRemoteAddr()` sau nginx là IP của nginx |
| Khách quay về từ cổng | Trang success đọc `gateway`, `vnp_ResponseCode`/`resultCode`, `vnp_TxnRef`/`orderId` để hiện thông báo (đang chờ xác nhận / đã hủy / thử nghiệm), rồi hỏi lại booking mỗi 4 giây tới khi IPN xác nhận | Các tham số này chỉ để hiển thị. Booking chỉ chuyển `PAID` qua IPN có chữ ký. Mã booking lấy từ tham chiếu `NV-<id>-…`, nên tab đang giữ một booking khác trong `sessionStorage` cũng không hiện nhầm |
| Link từ backend | Chỉ chuyển trang tới URL `http(s)` | Chặn `javascript:` / `data:` nếu phản hồi cổng bị sửa |
| Ngôn ngữ | Toàn bộ chữ trong panel theo vi/en (`booking.domestic.*`) | Bản cũ viết cứng tiếng Việt |

**Kiểm thử**:
- Backend: `DomesticPaymentCheckoutTest` (8):
  - danh sách cách trả ở prod và sandbox;
  - VietQR chưa cấu hình ở prod trả 503;
  - QR mang `NV-<id>` và đúng số tiền;
  - hold hết hạn bị từ chối;
  - khách khác không mở được (403), chưa đăng nhập bị 401;
  - VNPay dùng IP khách sau proxy và hết hạn cùng hold;
  - hold dài hơn 15 phút giữ hạn 15 phút của VNPay.
- Frontend: `domesticPayment.test.ts` (10): đọc kết quả VNPay/MoMo/sandbox, chỉ nhận mã `NV-<id>`, chặn URL không phải http(s), ánh xạ lỗi.
- Smoke test Chromium với backend giả (23 kiểm tra):
  - checkout hiện "Chuyển khoản · Ví" và không còn tài khoản giả;
  - trang success hiện QR, số tài khoản, số tiền, nội dung chuyển khoản; nút sao chép;
  - VNPay: rời sang cổng, quay về thấy "Đang chờ VNPay xác nhận", IPN xác nhận thì báo đã nhận tiền và ẩn panel;
  - MoMo sandbox bị hủy: báo chưa hoàn tất, vẫn cho trả lại;
  - hold hết hạn: báo lỗi, tải lại booking, ẩn panel;
  - link `javascript:` bị chặn; giao diện tiếng Anh;
  - không có cách trả nào: checkout ẩn lựa chọn, trang chi tiết không hiện panel.

**Chưa thử với cổng thật**: sandbox VNPay/MoMo và chuyển khoản VietQR thật qua SePay cần chạy ở staging.
