# Release notes — Đồng bộ ngôn ngữ & tiền tệ các trang khách hàng

- **Nhánh**: `feature/sync-pages-i18n-currency`
- **Ngày**: 2026-12-09
- **Quy ước cho developer**: [docs/i18n.md](../i18n.md)
- **Nợ kỹ thuật**: TD-39 đã xử lý ([technical-debt.md](../reports/technical-debt.md))
- **Backend / schema**: không thay đổi. Chỉ frontend, không cần migration hay rollback dữ liệu.

## 1. Khách thấy gì

| Trang | Trước | Sau |
|---|---|---|
| Xác nhận đặt phòng (`/booking/success`) | Tổng tiền VND bị in thành đô: **"$4,500,000"**; trạng thái hiện mã `PENDING_PAYMENT` | Theo cài đặt: `4.500.000 ₫` hoặc `$180`; trạng thái đã dịch; ngày theo ngôn ngữ |
| Khu tài khoản: menu, Tổng quan, Đặt phòng, Chi tiết booking, Yêu thích, Thông báo, Đánh giá, Hỗ trợ, form đánh giá | Phần lớn chữ cứng tiếng Anh; tiền luôn VND hoặc đoán đơn vị; ngày kiểu `en-GB`/`en-US` | Toàn bộ theo VI/EN; tiền theo VND/USD; ngày `vi-VN`/`en-GB`. Thêm nhãn trạng thái `EXPIRED` ("Hết hạn") và `NO_SHOW` ("Không đến") |
| Hoàn tiền / voucher nhỏ (vd. 50.000 ₫) | Bị coi là USD vì `< 100 000`: hiện **"$50,000"** hoặc **"1.250.000.000 ₫"** | `50.000 ₫` / `$2` |
| Lịch chọn ngày (trang Villas, trang đặt phòng) | Tên tháng, thứ tiếng Anh. **Lỗi ngày**: ở giờ Việt Nam, bấm ngày 10 → 12 gửi đi 9 → 11; ngày trả phòng của booking khác bị tô "đã kín" | Tháng/thứ theo ngôn ngữ; chọn 10 → 12 gửi đúng 10 → 12; ngày trả phòng của booking khác chọn được để nhận phòng |
| Ngày mặc định ở form đặt phòng | Trước 07:00 giờ Việt Nam, "hôm nay" là hôm qua (UTC) | Dùng ngày theo giờ máy khách |
| FAQ trang Hỗ trợ | Chỉ tiếng Anh; nói hoàn 100% khi hủy trước 7 ngày, 50% khi 3–7 ngày, nhận phòng 12:00 → **sai so với hệ thống** | Song ngữ; đúng chính sách backend: ≥ 3 ngày hoàn 100%, 1–2 ngày hoàn 50%, ngày nhận phòng trở đi không hoàn; nhận 14:00 / trả 11:00 như trang villa; mô tả đúng luồng thanh toán và thời gian giữ chỗ |
| Trang 404 | Trang 404 mặc định của Next.js (tiếng Anh); trang 404 riêng có câu "React migration" không được dùng | Trang 404 của site, song ngữ, có nút về trang chủ / xem villa |
| Bản đồ villa | "Loading map...", "Luxury Villa" | Theo ngôn ngữ |

Số liệu marketing viết bằng đô (thực đơn Dining, máy tính ưu đãi ở Offers, thẻ villa nổi bật ở trang chủ) giờ được quy đổi khi khách chọn VND, thay vì dựa vào heuristic.

## 2. Thay đổi kỹ thuật

- `shared/i18n/format.ts` (mới): `formatMoney`, `convertMoney`, `parseDate`, `toIsoDate`, `formatDate`, `formatDateTime`, `interpolate`.
- `useCurrency().formatCurrency(value, source = 'VND')`: bỏ heuristic; `useTranslation()` thêm `tOr`; hook mới `useDateFormat()`.
- Xóa các formatter riêng (`formatVnd`, `fmt`, `formatCurrency` USD trong `bookingUtils`, `ProfilePages`) và hàm chết `synthesizeNotifications`.
- `translations.ts`: namespace `account`, `calendar`, `notFound`; `bookings.status.EXPIRED/NO_SHOW`; `villas.map*`.
- `app/not-found.tsx` (mới) dùng `features/content/NotFoundPage` (đã bỏ BOM và `'use client'` lặp).

Không đổi: số tiền VietQR luôn VND (số khách phải chuyển khoản); nội dung thông báo do backend tạo vẫn ở ngôn ngữ backend gửi; trang admin.

## 3. Kiểm chứng

- `tsc --noEmit`, `npm run lint`, `next build`: sạch.
- Vitest: 85/85 (thêm `format.test.ts`, `translations.test.ts`, `supportFaqs.test.ts`); nhóm i18n chạy thêm ở `TZ=Asia/Ho_Chi_Minh` và `TZ=America/Los_Angeles`.
- Smoke Chromium (mock backend, múi giờ `Asia/Ho_Chi_Minh`), 41/41: trang xác nhận (vi/VND, en/USD, vi/USD), Tổng quan, Đặt phòng, Chi tiết booking, Yêu thích, Thông báo, Đánh giá, Hỗ trợ, 404 vi/en, lịch chọn ngày 10 → 12.
- Chưa kiểm chứng với backend thật và dữ liệu prod.

## 4. Lưu ý vận hành

- Tỷ giá hiển thị USD cố định 25 000 VND/USD (`VND_PER_USD`), chỉ để tham khảo; thanh toán luôn bằng VND.
- Cài đặt mặc định của khách mới vẫn là `vi` + `USD` (không đổi trong bản này).

## 5. Bổ sung — rà soát chữ tiếng Anh còn sót ở Trang chủ, Villa, Checkout

- **Nhánh**: `feature/i18n-home-villa-checkout`
- **Backend / schema**: không thay đổi. Chỉ frontend, không cần migration hay rollback dữ liệu.
- **Nợ kỹ thuật**: TD-51 (giảm thiểu ở frontend), TD-52, TD-53 (mới, còn mở)

### Khách thấy gì

| Chỗ | Trước (khi chọn Tiếng Việt) | Sau |
|---|---|---|
| Trang chủ — Hero | "PRIVATE RETREAT - VIET NAM", "Find stillness / in your villa.", "Scroll" | "Kỳ nghỉ riêng tư · Việt Nam", "Tìm thấy sự tĩnh lặng / trong biệt thự của bạn.", "Cuộn xuống" |
| Trang chủ — 3 villa nổi bật | Tên, nhãn loại phòng, mô tả, "Capacity", "6 Guests", "Starting at", "Explore Residence →" đều tiếng Anh | Toàn bộ tiếng Việt; giá ghi bằng VND như CSDL (28.750.000 ₫ / $1,150) |
| Trang chủ, danh sách villa, chi tiết villa, sơ đồ khu, so sánh, đặt nhanh | Tên villa, loại phòng ("Pool Villa"), tiện ích ("Private pool", "Breakfast"…) và mô tả lấy từ CSDL hiện tiếng Anh | Tiếng Việt cho mọi nội dung seed; nội dung admin thêm sau hiện nguyên bản (TD-53) |
| Tìm kiếm ở `/villas` | Chỉ khớp chữ tiếng Anh | Khớp cả chữ khách đang đọc ("vô cực" tìm ra villa có hồ bơi vô cực) |
| Bộ lọc loại phòng / tiện ích | Nhãn tiếng Anh | Nhãn tiếng Việt (giá trị lọc không đổi) |
| Checkout | "Credit Card", "Secure payment via Stripe", khối Mock ("Development Mode"…), ngày dạng `2027-01-10`, tên villa tiếng Anh | Đã dịch; ngày "10 thg 1, 2027" / "10 Jan 2027"; tên villa theo ngôn ngữ |
| Lỗi khi đặt phòng / thanh toán / gửi đánh giá / áp voucher | In nguyên câu server: khách EN thấy "Villa yêu cầu lưu trú tối thiểu 3 đêm", khách VI thấy "Validation failed", "Too many requests"; câu dự phòng "Failed to create booking"… | Theo ngôn ngữ khách, giữ con số ("This villa requires a minimum stay of 3 nights."); đổi VI/EN thì câu lỗi đổi theo; lỗi mạng có câu riêng |
| Checkout bằng Stripe → trang xác nhận | Lưu trạng thái tạm `Confirmed` (sai, và hiện chữ tiếng Anh) trước khi webhook xác nhận | `PENDING_PAYMENT` ("Chờ thanh toán") cho tới khi trang xác nhận đọc được trạng thái thật |
| Trang xác nhận (không có dữ liệu phiên) | Trạng thái hiện mã thô `PAID` | Đã dịch |
| Navbar, Footer, modal tìm phòng, ảnh | `aria-label`/`title`/`alt` tiếng Anh ("Primary navigation", "Switch Language", "Close modal", "Hillside Pool", "View photo 1"…); ảnh "nhịp 24 giờ" dùng tiêu đề tiếng Việt làm alt khi chọn EN | Theo ngôn ngữ |

### Thay đổi kỹ thuật

- `shared/i18n/apiErrors.ts` (mới): `apiErrorMessage(err, lang, t)`, `serverText()`, `API_ERROR_KEYS` (mã lỗi → `errors.api.*`).
- `features/villas/villaI18n.ts` (mới, hàm thuần) + `features/villas/useVillaText.ts` (hook). Bỏ `villas.data` (dịch theo **id**, sai khi id CSDL khác) và `villas.amenities` khỏi `translations.ts`.
- `useCheckout`: `error` giữ nguyên lỗi (`unknown`) thay vì chuỗi tiếng Anh; dữ liệu thành công dùng mã (`CARD`/`BANK_TRANSFER`, `PENDING_PAYMENT`).
- Áp dụng ở: `Hero`, `FeaturedResidences`, `HomePage`, `Navbar`, `Footer`, `VillasPage`, `VillaDetailPage`, `SanctuaryVisualizer`, `BookingPage`, `CheckoutPage`, `BookingSuccessPage`, `DomesticPaymentPanel`, `BookingSearchModal`; nhãn loại phòng ở Đặt phòng của tôi / Yêu thích.

Không đổi: tên thương hiệu (Nhu Villas, Stripe, VietQR); dữ liệu lưu trong `sessionStorage` vẫn ở dạng gốc; trang tài khoản/hồ sơ còn vài chỗ hiện lỗi thô (TD-52).

### Kiểm chứng

- `tsc --noEmit`, `npm run lint`, `next build`: sạch.
- Vitest 106/106 (thêm `apiErrors.test.ts`, `villaI18n.test.ts`; `translations.test.ts` kiểm thêm `home`, `nav`, `footer`, `villas`, `booking`, `errors`), chạy ở `TZ=UTC`, `Asia/Ho_Chi_Minh`, `America/Los_Angeles`.
- Smoke Chromium mới (mock backend trả dữ liệu giống seed và lỗi tiếng Việt), 43/43: trang chủ, `/villas` (sân khấu + tạp chí + tìm kiếm), chi tiết villa, trang đặt phòng (lỗi voucher), Checkout (ngày, tiền VND/USD, lỗi `MIN_STAY_NOT_MET` ở vi/en và khi đổi VI→EN). Smoke cũ của khu tài khoản vẫn 41/41.
- Chưa kiểm chứng với backend thật và dữ liệu prod.

## 6. Bổ sung — lỗi thô ở trang tài khoản (TD-52)

- **Nhánh**: `feature/i18n-account-errors`
- **Backend / schema**: không thay đổi. Chỉ frontend, không cần migration hay rollback dữ liệu.
- **Nợ kỹ thuật**: TD-52 đã xử lý; TD-54 (mới, còn mở): trang đăng nhập/đăng ký vẫn hiện lỗi thô.

### Khách thấy gì

| Chỗ | Trước | Sau |
|---|---|---|
| `/account/profile` | Gần như toàn bộ tiếng Anh viết cứng ("Personal Information", "Emergency Contact", "Save Changes", quốc tịch, quan hệ…) dù chọn Tiếng Việt | Theo ngôn ngữ khách. Giá trị đã lưu ("Viet Nam", "Spouse") giữ nguyên trong CSDL, chỉ nhãn được dịch |
| Lưu hồ sơ / đổi mật khẩu bị lỗi | Khách VI thấy "Email da duoc su dung" (không dấu) hoặc "Password confirmation does not match"; khách EN thấy "Mật khẩu hiện tại không đúng"; câu dự phòng "Failed to update profile." | Câu đúng ngôn ngữ ("Email này đã được một tài khoản khác sử dụng." / "This email is already used by another account."); số ký tự tối thiểu giữ từ câu server |
| Đổi mật khẩu thành công | "Password changed successfully" (câu tiếng Anh của server) | "Đã cập nhật mật khẩu." / "Password updated." |
| `/account/settings` lưu tuỳ chọn lỗi | "Invalid currency preference" | "Thông tin chưa hợp lệ…" / "Some details are not valid…" |
| `/account/bookings` hủy đơn lỗi | Không có thông báo nào, nút chỉ trở lại bình thường | Câu lỗi dưới nút hủy ("Đơn đặt phòng đã được hủy trước đó"; lỗi khác: "Không hủy được đơn. Vui lòng thử lại hoặc liên hệ lễ tân.") |
| Form đánh giá (chi tiết đơn, `/reviews`) | Lỗi server thô; thiếu đơn → "Đã xảy ra lỗi"; câu cảm ơn luôn tiếng Việt | Lỗi theo ngôn ngữ, dự phòng "Không thể gửi đánh giá."; thiếu đơn → "Vui lòng chọn đơn đặt phòng"; câu cảm ơn đổi theo VI/EN |

Mọi câu lỗi ở trên đổi theo khi khách bấm đổi VI/EN mà không phải thao tác lại.

### Thay đổi kỹ thuật

- `apiErrorMessage(err, lang, t, fallback?)`: tham số `fallback` thay câu chung khi màn hình có câu cụ thể hơn. Mã lỗi đã biết và lỗi mạng vẫn được ưu tiên hơn `fallback`.
- `API_ERROR_KEYS` thêm 11 mã: `ALREADY_CANCELLED`, `ALREADY_COMPLETED`, `EMAIL_TAKEN`, `EMAIL_EXISTS`, `INVALID_EMAIL`, `WEAK_PASSWORD`, `PASSWORD_MISMATCH`, `INVALID_CURRENT_PASSWORD`, `FILE_STORAGE_ERROR`, `FILE_TOO_LARGE`, `INVALID_PREFERENCES`. Câu không dấu của `ProfileService` ("Email da duoc su dung") không được coi là tiếng Việt, nên khách VI thấy bản dịch có dấu.
- Khóa mới: `account.profilePage.*`, `account.bookingActions.cancelFailed`, `errors.api.{alreadyCancelled, cannotCancelCompleted, emailTaken, emailInvalid, weakPassword, passwordMismatch, currentPasswordWrong, avatarInvalid, fileTooLarge}`.
- Áp dụng ở: `account/ProfilePage`, `account/SettingsPage`, `account/BookingsPage` (BookingActions), `account/components/ReviewForm`, `profile/ProfilePages` (ReviewsPage). Lỗi được lưu dạng `unknown` và dịch khi hiển thị.
- Xóa `features/profile/ProfileSettingsPage.tsx`: không có route nào dùng; `/account/profile` và `/account/settings` thay thế.

### Kiểm chứng

- `tsc --noEmit`, `npm run lint`, `next build`: sạch.
- Vitest 111/111 (thêm 5 ca trong `apiErrors.test.ts`: `fallback`, email không dấu, độ dài mật khẩu, lỗi mật khẩu hai chiều, lỗi upload/tuỳ chọn tiếng Anh). Chạy ở `TZ=UTC`, `Asia/Ho_Chi_Minh` và `America/Los_Angeles`.
- Smoke Chromium mới, 28/28. Mock backend trả đúng câu lỗi của backend thật. Các luồng được kiểm: hồ sơ (không còn chữ tiếng Anh cũ, `EMAIL_TAKEN`, `INVALID_CURRENT_PASSWORD`, đổi VI→EN, kiểm tra độ dài, thành công), hủy đơn (409 và 500), cài đặt, form đánh giá ở chi tiết đơn, `/reviews`. Smoke cũ vẫn qua: khu tài khoản 41/41, Trang chủ/Villa/Checkout 43/43.
- Chưa kiểm chứng với backend thật và dữ liệu prod.

## 7. Bổ sung — lỗi thô ở trang đăng nhập, đăng ký, quên mật khẩu, xác thực email (TD-54)

- **Nhánh**: `feature/i18n-auth-errors`
- **Backend / schema**: không thay đổi. Chỉ frontend, không cần migration hay rollback dữ liệu.
- **Nợ kỹ thuật**: TD-54 đã xử lý; TD-55 (mới, còn mở): câu xác nhận ở trang Liên hệ.

### Khách thấy gì

| Chỗ | Trước | Sau |
|---|---|---|
| Đăng nhập sai | Khách EN thấy "Sai tên đăng nhập hoặc mật khẩu" | "The username or password is incorrect." |
| Đăng nhập sai quá nhiều lần | Khách EN thấy câu khóa 15 phút bằng tiếng Việt | "…Please try again in 15 minutes." (số phút lấy từ server) |
| Đăng ký trùng tên/email, tên quá ngắn, đăng ký tạm đóng | Câu tiếng Việt của server cho mọi khách | Theo ngôn ngữ khách |
| Quên mật khẩu | Khách VI thấy câu tiếng Anh "If an account exists for that email…" | "Nếu email này có tài khoản, chúng tôi đã gửi liên kết đặt lại mật khẩu." |
| Đặt lại mật khẩu | Link hỏng/hết hạn và câu thành công luôn tiếng Việt | Theo ngôn ngữ khách |
| **Xác thực email bằng link hợp lệ** | Thoáng hiện "thành công" rồi chuyển thành **"Link xác thực không hợp lệ hoặc đã hết hạn"**: trang gọi API lại sau mỗi lần render, token chỉ dùng được một lần (email vẫn được xác thực ở backend) | Gọi API đúng một lần; hiện "Email verified." / "Email đã được xác thực" |
| Thông báo ở `/login` sau khi đăng ký | "Quý khách có thể đăng nhập ngay", nhưng tài khoản chưa xác thực email sẽ bị báo sai mật khẩu; câu bị "đóng băng" theo ngôn ngữ lúc mở trang | Nhắc mở link xác thực trong email trước khi đăng nhập; đổi theo VI/EN |
| Lỗi Google / Apple, lỗi chống bot (Turnstile) | Đúng ngôn ngữ lúc xảy ra nhưng không đổi khi khách bấm VI/EN | Đổi theo |

Mọi câu lỗi và câu thông báo trên các trang này đổi theo khi khách bấm VI/EN.

### Thay đổi kỹ thuật

- `features/auth/authFlow.ts`: `AuthProblem` (`{ key }` | `{ error }` | `{ oauth }`) và `authProblemText(problem, lang, t)`. Thứ tự: captcha (`captchaErrorMessage`) → `apiErrorMessage`.
- `GoogleSignInButton`, `AppleSignInButton`, `SocialSignIn`: `onError` nhận lỗi gốc `{ error, provider }` thay vì câu đã dịch.
- `VerifyEmailPage`: `useQuery` (`retry: false`, `staleTime`/`gcTime: Infinity`), không còn `useEffect` phụ thuộc `t`.
- `API_ERROR_KEYS` thêm `INVALID_CREDENTIALS`, `LOCKED`, `USERNAME_TAKEN`, `USERNAME_EXISTS`, `INVALID_USERNAME`, `REGISTRATION_UNAVAILABLE`, `INVALID_TOKEN`, `EXPIRED_TOKEN`. Câu `errors.api.weakPassword` bỏ chữ "mới" vì giờ dùng chung cho đăng ký và đặt lại mật khẩu.
- Khóa mới: `auth.notice*`, `auth.registerSuccess`, `auth.resetLinkSent`, `auth.passwordResetDone`, `errors.api.{invalidCredentials, accountLocked, usernameTaken, usernameInvalid, registrationUnavailable, linkInvalid, linkExpired}`.

### Kiểm chứng

- `tsc --noEmit`, `npm run lint`, `next build`: sạch.
- Vitest 118/118 (thêm `authProblemText` trong `authFlow.test.ts` và 3 ca mã lỗi xác thực trong `apiErrors.test.ts`).
- Smoke Chromium mới 22/22. Mock backend trả đúng câu của `AuthApi`, và mỗi token xác thực chỉ dùng được một lần. Các luồng được kiểm:
  - xác thực email: link đúng, link sai, thiếu token, đổi VI/EN, số lần gọi API;
  - đăng nhập: sai mật khẩu, bị khóa, thông báo sau đăng ký;
  - đăng ký trùng tên;
  - quên và đặt lại mật khẩu.
- Chạy cùng kịch bản trên bản `main` cũ: link hợp lệ bị gọi API 3 lần và báo "Link xác thực không hợp lệ hoặc đã hết hạn". Lỗi này có thật, không chỉ suy ra từ code.
- Smoke cũ vẫn qua: Apple, Google, Turnstile (đăng ký + AI chat).
- Chưa kiểm chứng với backend thật, email thật và Google/Apple thật.

## 8. Bổ sung — trang Liên hệ (TD-55)

- **Nhánh**: `feature/i18n-contact-page`
- **Backend / schema**: không thay đổi. Chỉ frontend, không cần migration hay rollback dữ liệu.
- **Nợ kỹ thuật**: TD-55 đã xử lý.

### Khách thấy gì

| Chỗ | Trước | Sau |
|---|---|---|
| Gửi yêu cầu thành công | Khách EN thấy câu tiếng Việt của server kèm "(Mã phiếu: TKT-…)" | "Your request has reached our Head Butler…" và dòng riêng "Ticket number: TKT-…"; khách VI giữ câu của server và "Mã phiếu: TKT-…" |
| Server không trả mã phiếu | Hiện mã giả "NV-VIP": khách có thể đọc mã này cho quản gia nhưng không tra được | Không hiện dòng mã phiếu |
| Gửi lỗi | Mọi lỗi (bị giới hạn tần suất, sai dữ liệu, mất mạng, lỗi server) đều thành một câu chung | Nói đúng lý do: thao tác quá nhanh, thông tin chưa hợp lệ, mất kết nối; lỗi khác vẫn gợi ý gọi hotline |
| Tiêu đề chỉ có khoảng trắng | Gửi đi rồi server từ chối, khách thấy câu chung | Chặn ngay trên trang, nhắc điền tiêu đề |
| Nội dung quá dài | Gửi đi rồi bị từ chối | Ô nhập dừng ở giới hạn của server (tên/email/tiêu đề 255, điện thoại 64, nội dung 5000 ký tự) |
| Cột trái cho khách EN | Địa chỉ, "Theo giờ bay thực tế", "24/7 Trực chiến" bằng tiếng Việt | "Pine Peninsula, Tuyen Lam Lake, Ward 4, Da Lat, Viet Nam", "Timed to your flight", "24/7 On duty" |

Câu xác nhận và câu lỗi đổi theo khi khách bấm VI/EN.

### Thay đổi kỹ thuật

- `features/content/contactForm.ts` (mới):
  - `CONTACT_LIMITS` lấy theo `ContactRequest.java`.
  - `contactFormProblem` kiểm tra trước khi gửi.
  - `contactProblemText` dịch lỗi: `apiErrorMessage`, dự phòng là `content.contact.sendFailed`.
  - `contactReceiptText` dựng câu xác nhận: `serverText` cho câu chính, khóa dịch cho nhãn mã phiếu.
- `ContactPage.tsx` lưu lỗi và câu trả về gốc rồi dịch khi render. Hộp lỗi có `role="alert"`, hộp xác nhận có `role="status"`.
- Khóa dịch mới: `content.contact.{fillRequired, sendFailed, sent, ticket}`.

### Kiểm chứng

- `tsc --noEmit`, `npm run lint`, `next build`: sạch.
- Vitest 133/133 (thêm `contactForm.test.ts`, 15 ca), chạy ở 3 múi giờ.
- Smoke Chromium 23/23, mock backend trả đúng câu của `ContactApi`. Các ca đã kiểm:
  - Gửi thành công (VI): câu của server và mã phiếu; đổi sang EN thì cả hai đổi theo.
  - Server không trả mã phiếu.
  - Tiêu đề toàn khoảng trắng: không gọi API.
  - Bị giới hạn tần suất (EN), đổi sang VI.
  - Lỗi server 500 (VI).
  - Giới hạn độ dài các ô.
  - Trang EN không còn chữ tiếng Việt: quét toàn bộ chữ, placeholder và thuộc tính trong `main`.
- Chưa kiểm chứng với backend thật.
