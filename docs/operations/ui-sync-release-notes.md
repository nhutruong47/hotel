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
