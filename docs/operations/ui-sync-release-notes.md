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
