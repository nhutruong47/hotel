# ADR-0012: Đẩy realtime bằng STOMP qua WebSocket, broker in-memory, xác thực bằng session hiện có

- **Status**: Accepted
- **Date**: 2026-12-08
- **Liên quan**: [ADR-0004](0004-transactional-outbox-rabbitmq.md), [ADR-0005](0005-session-auth-spring-session-redis.md), [ADR-0007](0007-docker-compose-vps-deployment.md), [ADR-0011](0011-observability-stack.md), [realtime-release-notes.md](../operations/realtime-release-notes.md), rủi ro R-28 và R-29

## Context

Trước thay đổi này, UI chỉ thấy dữ liệu mới khi người dùng tải lại trang. Hệ quả:

- Khách chuyển khoản SePay xong vẫn thấy booking `PENDING_PAYMENT`, dù webhook đã xác nhận (BUSINESS_AUDIT #7).
- Lễ tân không biết có booking mới, thanh toán cần đối soát hay yêu cầu hoàn tiền thủ công nếu không bấm tải lại.
- Thông báo in-app (`notifications`) chỉ có API CRUD, không có kênh đẩy (NOTIFICATIONS_AUDIT).

Hệ thống chạy **một backend** trên một VPS (ADR-0007). Xác thực bằng **server session** (cookie `JSESSIONID`) qua `SessionAuthBridgeFilter`. Frontend dùng React Query.

## Problem

Cần đẩy thay đổi trạng thái tới đúng người, ngay khi thay đổi đã được commit, mà không làm yếu mô hình bảo mật và không thêm hạ tầng.

## Options Considered

| Option | Ưu | Nhược |
|---|---|---|
| A. Polling định kỳ (React Query `refetchInterval`) | Không cần hạ tầng mới | Trễ bằng chu kỳ poll; tải DB tăng theo số tab mở; không có toast tức thời |
| B. Server-Sent Events | Đơn giản, chỉ một chiều | Mỗi kênh một kết nối HTTP; phải tự viết định tuyến theo user/role; không có sẵn đường mở rộng sang chat hai chiều |
| C. **STOMP qua WebSocket, Spring simple broker** | Có sẵn user destination (`convertAndSendToUser`), interceptor phân quyền theo frame, heartbeat; client `@stomp/stompjs` tự reconnect; sau này đổi sang broker relay mà không đổi contract | Broker in-memory: chỉ đúng khi chạy **một** backend instance |
| D. STOMP + RabbitMQ STOMP relay ngay từ đầu | Scale ngang được | Phải bật plugin `rabbitmq_stomp`, thêm `reactor-netty`, thêm điểm hỏng (RabbitMQ chết thì mất realtime) cho một nhu cầu chưa có |
| E. Dịch vụ ngoài (Pusher, Ably) | Không phải vận hành | Dữ liệu khách đi qua bên thứ ba; tốn phí; phải ký token riêng |

## Decision

Chọn **C**. Đường nâng cấp sang **D** được giữ sẵn: chỉ đổi `enableSimpleBroker` thành `enableStompBrokerRelay`, client và destination giữ nguyên.

**Endpoint và contract** (`realtime/RealtimeDestinations`):
- Endpoint: `/api/v1/ws`, WebSocket thuần, không dùng SockJS. Đặt dưới `/api` để dùng chung định tuyến, session và quy tắc ở edge (nginx; rewrite `/api` của Next.js khi dev).
- Chỉ server đẩy xuống. Frame `SEND` từ client bị từ chối.

| Destination | Ai được subscribe | Nội dung |
|---|---|---|
| `/user/queue/notifications` | Mọi user đã đăng nhập (chỉ nhận của chính mình) | `NotificationResponse` vừa tạo |
| `/user/queue/bookings` | Như trên | `{bookingId, roomId, fromStatus, toStatus, occurredAt}` cho booking của chính mình |
| `/topic/staff/bookings` | STAFF, MANAGER, ADMIN | Như trên, cho mọi booking |

**Nguồn sự kiện**: domain event, phát sau commit.
- `BookingStatusTransition` công bố `BookingStatusChangedEvent` qua `@DomainEvents` của Spring Data. Mọi nơi ghi lịch sử trạng thái (BookingService, PaymentService gồm cả đối soát và hoàn tiền thủ công) đều đi qua `transitionRepository.save`, nên không chỗ nào bị sót.
- `NotificationService.createNotification` công bố `NotificationCreatedEvent`.
- `RealtimeRelay` nghe bằng `@TransactionalEventListener(AFTER_COMMIT, fallbackExecution = true)`. Thay đổi bị rollback không bao giờ được đẩy đi. Lỗi khi đẩy chỉ ghi log, không làm hỏng request đã commit.
- Payload chỉ gồm id và trạng thái: không có lý do nội bộ, thông tin thanh toán hay dữ liệu cá nhân. Client coi push là **gợi ý để refetch** qua REST API có phân quyền, không phải nguồn dữ liệu.

**Bảo mật**:
1. *Xác thực handshake*: Spring Security đã yêu cầu đăng nhập cho `/api/v1/**`. `SessionHandshakeInterceptor` lấy principal (user id, role) từ `SecurityContext`, nơi `SessionAuthBridgeFilter` vừa nạp lại user từ DB. Không có session thì trả 401.
2. *Chống CSWSH*: cookie session ở prod là `SameSite=None`. Vì vậy endpoint chỉ nhận `Origin` nằm trong `app.cors.allowed-origins` (danh sách giống CORS), cùng origin luôn được nhận. Trình duyệt luôn gửi `Origin` khi handshake WebSocket.
3. *Phân quyền theo frame*: `StompAuthorizationInterceptor`.
   - CONNECT cần principal.
   - SUBSCRIBE chỉ được vào danh sách trên, và **kiểm tra lại user trong DB mỗi lần** (bị khóa, chưa xác thực email hoặc đã hạ quyền đều bị từ chối).
   - SEND bị từ chối.
   - Vi phạm thì server trả frame ERROR rồi đóng socket.
4. *Thu hồi kết nối*: socket sống lâu hơn request HTTP. `RealtimeSessionRegistry` đóng socket (mã 1008) trong hai trường hợp:
   - khi HTTP session kết thúc: logout hoặc hết hạn (`HttpSessionEventPublisher`);
   - khi quyền truy cập đổi: đổi role, khóa hoặc mở khóa (`UserAccessChangedEvent`).

   Client sau đó hỏi lại `/auth/session`: hết phiên thì dừng, đổi role thì kết nối lại với subscription đúng.
5. *Giới hạn tài nguyên*:
   - Frame vào tối đa 8 KB; buffer gửi 256 KB và thời gian gửi tối đa 15 giây (client chậm bị cắt).
   - Phải CONNECT trong 15 giây.
   - Heartbeat 10 giây mỗi chiều.
   - Ở nginx: 1 handshake/giây (burst 10) và tối đa 10 socket mỗi IP.

**Frontend**: `RealtimeProvider` (bọc toàn app, dưới `SessionProvider`).
- Chỉ kết nối khi server đã xác nhận session.
- Reconnect với backoff lũy thừa, tối đa 60 giây.
- Event được map sang `invalidateQueries` theo query key (`realtimeEvents.ts`, có unit test). Sau khi kết nối lại, các query đó được refetch để bù sự kiện bị lỡ. Thông báo mới hiện toast (`aria-live`).
- Tắt bằng `NEXT_PUBLIC_REALTIME_ENABLED=false`; phía backend tắt bằng `APP_REALTIME_ENABLED=false`.

**Scheduler**: broker đăng ký `messageBrokerTaskScheduler`, khiến Spring Boot không tự tạo `taskScheduler` nữa, và các job `@Scheduled` sẽ chạy nhờ trên thread heartbeat. `SchedulerConfig` vì vậy khai báo bean `taskScheduler` riêng. Test kiểm tra router của `@Scheduled` chọn đúng bean này.

## Consequences

- Khách thấy booking chuyển `PAID` ngay khi webhook xác nhận; lễ tân và admin thấy booking mới, đối soát và hoàn tiền mà không cần tải lại trang.
- Thêm metric `hotel_realtime_sessions` (số socket đang mở).
- **Chỉ chạy được một backend instance** khi realtime đang bật (R-28). Muốn scale ngang phải chuyển sang broker relay (option D), kèm sticky session hoặc Spring Session (ADR-0005).
- Từ chối frame sai quyền sinh log ERROR `StompSubProtocolHandler` (mỗi lần một dòng, socket bị đóng). Đó là tín hiệu client sai hoặc bị dò, không phải lỗi server.
- Render free tier vẫn chạy được, vì backend tự phục vụ WebSocket. Instance ngủ thì client tự reconnect khi nó thức dậy.

## Trade-offs

- Push là best-effort: không có replay. Client bù bằng refetch khi kết nối lại; trạng thái thật luôn ở DB và REST API.
- Kiểm tra lại DB ở mỗi SUBSCRIBE tốn một truy vấn theo khóa chính. Mỗi kết nối chỉ subscribe 2–3 lần nên chi phí không đáng kể, đổi lại quyền bị thu hồi có hiệu lực ngay.
- Không dùng `spring-security-messaging` với CSRF token trong frame CONNECT. Origin allowlist cộng với cookie session đã đủ chống CSWSH cho kênh **chỉ đọc**. Nếu sau này cho client gửi (chat), cần đánh giá lại và thêm CSRF token vào CONNECT.
