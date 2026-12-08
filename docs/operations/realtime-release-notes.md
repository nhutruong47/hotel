# Release notes — Realtime (WebSocket)

- **Ngày**: 2026-12-08
- **Quyết định**: [ADR-0012](../adr/0012-realtime-websocket-stomp.md)
- **Rủi ro**: R-28 (một backend instance), R-29 (lạm dụng kênh WebSocket, đã giảm thiểu)

## 1. Người dùng thấy gì

| Ai | Trước | Sau |
|---|---|---|
| Khách | Chuyển khoản xong phải tải lại trang mới thấy booking `PAID` | Trang booking, danh sách booking và lịch trống tự cập nhật khi trạng thái đổi. Thông báo mới hiện toast ở góc màn hình |
| Lễ tân / quản lý / admin | Phải tải lại dashboard để thấy booking mới, check-in/out, hủy | Dashboard, danh sách booking, check-in/out hôm nay, doanh thu, occupancy tự làm mới |
| Admin | Thanh toán cần đối soát và yêu cầu hoàn tiền thủ công chỉ thấy khi mở trang | Toast ngay lập tức, hàng đợi thanh toán và hàng đợi hoàn tiền tự làm mới |

Không có trang nào đổi giao diện, ngoài toast thông báo.

## 2. Thay đổi kỹ thuật

**Backend (`com.hsf.hotel.realtime`)**
- `WebSocketConfig`: endpoint STOMP `/api/v1/ws`, simple broker, heartbeat 10 giây, giới hạn frame, buffer và thời gian gửi.
- `SessionHandshakeInterceptor`: chỉ nhận handshake có session đăng nhập; principal là user id.
- `StompAuthorizationInterceptor`: whitelist destination, kiểm tra lại user trong DB mỗi lần SUBSCRIBE, chặn SEND.
- `RealtimeSessionRegistry`: đóng socket khi logout, khi session hết hạn, khi đổi role hoặc khóa tài khoản. Metric `hotel.realtime.sessions`.
- `RealtimeRelay`: đẩy `BookingStatusChangedEvent` và `NotificationCreatedEvent` **sau commit**.

**Domain events**
- `BookingStatusTransition` công bố `BookingStatusChangedEvent` qua `@DomainEvents`.
- `NotificationService.createNotification` công bố `NotificationCreatedEvent`.
- `UserService.disableUser`/`enableUser` và `PUT /users/{id}/role` công bố `UserAccessChangedEvent`.

**Scheduler**: thêm bean `taskScheduler` (`SchedulerConfig`). Nếu không có bean này, broker WebSocket khiến các job `@Scheduled` chạy trên thread heartbeat của broker.

**Frontend**
- `@stomp/stompjs` 7.5.0 (Apache-2.0, không kéo theo dependency nào).
- `RealtimeProvider` bọc toàn app: kết nối khi đã đăng nhập, reconnect với backoff lũy thừa, map event sang `invalidateQueries`, refetch để bù sau khi kết nối lại, hiện toast.

**Hạ tầng**: nginx thêm `location = /api/v1/ws` (Upgrade, `limit_conn ws_conn 10`, `limit_req zone=ws`). Frontend có thêm build arg `NEXT_PUBLIC_REALTIME_ENABLED` và `NEXT_PUBLIC_REALTIME_URL`.

## 3. Kiểm thử

| Test | Kiểm chứng |
|---|---|
| `RealtimeIntegrationTest` (server thật, đăng nhập qua HTTP, client STOMP thật, profile test lazy-init như prod) | Handshake ẩn danh bị từ chối. Origin lạ bị từ chối dù có session. Thông báo chỉ tới chủ sở hữu. Transition đã commit tới khách và staff, payload không có `reason`. Transition bị rollback không được đẩy. Khách subscribe kênh staff thì nhận ERROR và socket bị đóng. SEND bị từ chối. Logout đóng socket. Đổi quyền đóng socket của đúng user đó. Socket được đếm. `@Scheduled` dùng `taskScheduler`, không dùng scheduler của broker |
| `StompAuthorizationInterceptorTest` | Luật CONNECT, SUBSCRIBE và SEND. Role được kiểm tra lại trong DB (STAFF bị hạ quyền bị từ chối). User bị khóa, chưa xác thực email hoặc đã xóa bị từ chối. Destination lạ hoặc đã resolve bị từ chối mà không cần truy vấn DB |
| `SessionHandshakeInterceptorTest` | Principal lấy đúng user id và role cao nhất. Ẩn danh hoặc thiếu user id thì bị từ chối |
| `BookingStatusTransitionEventsTest` | Domain event chỉ mang id và trạng thái |
| `realtimeEvents.test.ts` (Vitest) | Map event sang query key, catch-up, URL ws/wss, parse an toàn, chỉ mở link nội bộ |

**Smoke test tay (2026-12-08)**: backend profile `dev` chạy sau `next dev`, đi qua rewrite `/api` của Next.js. Đây cũng là đường dùng trên Render.
- Admin đăng nhập: nhận `CONNECTED`, subscribe kênh thông báo và kênh staff không lỗi.
- Ẩn danh và Origin lạ bị từ chối handshake.
- Tạo booking bằng `POST /api/v1/bookings`: nhận push trên cả `/user/queue/bookings` và `/topic/staff/bookings`, payload chỉ có id và trạng thái.

**Chưa kiểm chứng**: đường nginx TLS (`wss://`) trên VPS. Cấu hình nginx đã qua `nginx -t` trong CI. Sau khi deploy cần kiểm tra tay:
1. Đăng nhập, mở DevTools → Network → WS, thấy `/api/v1/ws` trả `101`.
2. Đổi trạng thái một booking từ trang admin; tab của khách phải tự cập nhật.

## 4. Vận hành

- Không có service mới và không có migration DB.
- Chỉ chạy **một** backend khi realtime đang bật.
- Tắt khẩn cấp bằng `APP_REALTIME_ENABLED=false`, UI quay về hành vi cũ.
- Xử lý sự cố: [runbook.md — Realtime không cập nhật](runbook.md#realtime-không-cập-nhật).
