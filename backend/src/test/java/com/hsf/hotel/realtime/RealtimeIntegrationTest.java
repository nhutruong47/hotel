package com.hsf.hotel.realtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.booking.model.BookingStatus;
import com.hsf.hotel.booking.model.BookingStatusTransition;
import com.hsf.hotel.booking.repository.BookingRepository;
import com.hsf.hotel.booking.repository.BookingStatusTransitionRepository;
import com.hsf.hotel.notification.service.NotificationService;
import com.hsf.hotel.room.model.Room;
import com.hsf.hotel.room.model.RoomTypeEntity;
import com.hsf.hotel.room.repository.RoomRepository;
import com.hsf.hotel.room.repository.RoomTypeRepository;
import com.hsf.hotel.user.model.User;
import com.hsf.hotel.user.model.UserRole;
import com.hsf.hotel.user.repository.UserRepository;
import com.hsf.hotel.user.service.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.scheduling.config.TaskSchedulerRouter;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * ADR-0012 end to end on a real server: sign in over HTTP, open the STOMP socket
 * with the session cookie, receive pushes. Uses the test profile, which (like prod)
 * runs with lazy bean initialization.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:realtime;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE"
})
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RealtimeIntegrationTest {

    private static final String PASSWORD = "Realtime#Pass1";
    /** In the default app.cors.allowed-origins list. */
    private static final String ALLOWED_ORIGIN = "http://localhost:5173";
    private static final long WAIT_SECONDS = 5;

    @LocalServerPort private int port;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private NotificationService notificationService;
    @Autowired private UserService userService;
    @Autowired private RoomRepository roomRepository;
    @Autowired private RoomTypeRepository roomTypeRepository;
    @Autowired private BookingRepository bookingRepository;
    @Autowired private BookingStatusTransitionRepository transitionRepository;
    @Autowired private SimpMessagingTemplate messaging;
    @Autowired private RealtimeSessionRegistry sessionRegistry;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private ApplicationContext applicationContext;

    @MockBean private RabbitTemplate rabbitTemplate;

    private final HttpClient http = HttpClient.newHttpClient();
    private final List<StompSession> opened = new ArrayList<>();
    private WebSocketStompClient stompClient;
    private User guest;
    private User otherGuest;
    private User staff;

    @BeforeEach
    void setUp() {
        long s = System.nanoTime();
        guest = user("rt_guest_" + s, UserRole.USER);
        otherGuest = user("rt_other_" + s, UserRole.USER);
        staff = user("rt_staff_" + s, UserRole.STAFF);

        stompClient = new WebSocketStompClient(new StandardWebSocketClient());
        MappingJackson2MessageConverter converter = new MappingJackson2MessageConverter();
        converter.setObjectMapper(objectMapper);
        stompClient.setMessageConverter(converter);
    }

    @AfterEach
    void tearDown() {
        for (StompSession session : opened) {
            if (session.isConnected()) {
                session.disconnect();
            }
        }
        stompClient.stop();
    }

    @Test
    @DisplayName("handshake without a signed-in session is refused")
    void anonymousHandshakeIsRefused() {
        assertThatThrownBy(() -> connect(null, ALLOWED_ORIGIN, new Lifecycle()))
                .isInstanceOf(ExecutionException.class);
    }

    @Test
    @DisplayName("open sockets are counted for the hotel.realtime.sessions gauge")
    void openSocketsAreTracked() throws Exception {
        connect(login(guest), ALLOWED_ORIGIN, new Lifecycle());
        assertThat(sessionRegistry.countForUser(guest.getId())).isEqualTo(1);
        assertThat(sessionRegistry.activeSessions()).isPositive();
    }

    @Test
    @DisplayName("handshake from a foreign Origin is refused even with a valid session (CSWSH)")
    void foreignOriginIsRefused() throws Exception {
        String cookie = login(guest);
        assertThatThrownBy(() -> connect(cookie, "https://evil.example", new Lifecycle()))
                .isInstanceOf(ExecutionException.class);
    }

    @Test
    @DisplayName("a new notification reaches only its owner")
    void notificationIsPushedToItsOwnerOnly() throws Exception {
        StompSession mine = connect(login(guest), ALLOWED_ORIGIN, new Lifecycle());
        StompSession theirs = connect(login(otherGuest), ALLOWED_ORIGIN, new Lifecycle());
        Inbox myInbox = subscribeUser(mine, guest, RealtimeDestinations.USER_NOTIFICATIONS);
        Inbox theirInbox = subscribeUser(theirs, otherGuest, RealtimeDestinations.USER_NOTIFICATIONS);

        notificationService.createNotification(guest, "Đặt phòng đã xác nhận", "Booking #1", "BOOKING", "/account/bookings/1");

        Map<String, Object> pushed = myInbox.next();
        assertThat(pushed).isNotNull();
        assertThat(pushed.get("title")).isEqualTo("Đặt phòng đã xác nhận");
        assertThat(pushed.get("link")).isEqualTo("/account/bookings/1");
        assertThat(pushed).containsKey("id").containsKey("createdAt");
        assertThat(theirInbox.none()).isTrue();
    }

    @Test
    @DisplayName("a committed booking transition reaches the guest and the staff feed, with ids only")
    void bookingTransitionIsPushedToGuestAndStaff() throws Exception {
        Booking booking = booking(guest);
        StompSession guestSession = connect(login(guest), ALLOWED_ORIGIN, new Lifecycle());
        StompSession staffSession = connect(login(staff), ALLOWED_ORIGIN, new Lifecycle());
        StompSession otherSession = connect(login(otherGuest), ALLOWED_ORIGIN, new Lifecycle());
        Inbox guestInbox = subscribeUser(guestSession, guest, RealtimeDestinations.USER_BOOKINGS);
        Inbox otherInbox = subscribeUser(otherSession, otherGuest, RealtimeDestinations.USER_BOOKINGS);
        Inbox staffInbox = subscribeTopic(staffSession, RealtimeDestinations.STAFF_BOOKINGS);

        new TransactionTemplate(transactionManager).executeWithoutResult(tx ->
                transitionRepository.save(new BookingStatusTransition(
                        booking, BookingStatus.PENDING_PAYMENT, BookingStatus.PAID, null, "Payment confirmed: TX-1")));

        Map<String, Object> toGuest = guestInbox.next();
        assertThat(toGuest).isNotNull();
        assertThat(toGuest.get("bookingId")).isEqualTo(booking.getId());
        assertThat(toGuest.get("fromStatus")).isEqualTo("PENDING_PAYMENT");
        assertThat(toGuest.get("toStatus")).isEqualTo("PAID");
        assertThat(toGuest).doesNotContainKey("reason");

        Map<String, Object> toStaff = staffInbox.next();
        assertThat(toStaff).isNotNull();
        assertThat(toStaff.get("bookingId")).isEqualTo(booking.getId());
        assertThat(toStaff.get("roomId")).isEqualTo(booking.getRoom().getId());

        assertThat(otherInbox.none()).isTrue();
    }

    @Test
    @DisplayName("a rolled-back transition is never announced")
    void rolledBackTransitionIsNotPushed() throws Exception {
        Booking booking = booking(guest);
        StompSession guestSession = connect(login(guest), ALLOWED_ORIGIN, new Lifecycle());
        Inbox guestInbox = subscribeUser(guestSession, guest, RealtimeDestinations.USER_BOOKINGS);

        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            transitionRepository.save(new BookingStatusTransition(
                    booking, BookingStatus.PENDING_PAYMENT, BookingStatus.CANCELLED, null, "rolled back"));
            tx.setRollbackOnly();
        });

        assertThat(guestInbox.none()).isTrue();
    }

    @Test
    @DisplayName("a guest cannot subscribe to the staff feed: ERROR frame and the socket is closed")
    void guestIsRefusedTheStaffFeed() throws Exception {
        Lifecycle lifecycle = new Lifecycle();
        StompSession session = connect(login(guest), ALLOWED_ORIGIN, lifecycle);
        Inbox inbox = new Inbox();
        session.subscribe(RealtimeDestinations.STAFF_BOOKINGS, inbox);

        assertThat(lifecycle.errorFrame.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        assertThat(lifecycle.closed.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();

        messaging.convertAndSend(RealtimeDestinations.STAFF_BOOKINGS, Map.of("bookingId", 1));
        assertThat(inbox.none()).isTrue();
    }

    @Test
    @DisplayName("client SEND frames are refused")
    void clientSendIsRefused() throws Exception {
        Lifecycle lifecycle = new Lifecycle();
        StompSession session = connect(login(staff), ALLOWED_ORIGIN, lifecycle);

        session.send(RealtimeDestinations.STAFF_BOOKINGS, Map.of("forged", true));

        assertThat(lifecycle.errorFrame.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        assertThat(lifecycle.closed.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    @DisplayName("logout closes the user's open socket")
    void logoutClosesTheSocket() throws Exception {
        String cookie = login(guest);
        Lifecycle lifecycle = new Lifecycle();
        connect(cookie, ALLOWED_ORIGIN, lifecycle);

        HttpResponse<String> logout = http.send(HttpRequest.newBuilder(URI.create(base() + "/api/v1/auth/logout"))
                .header(HttpHeaders.COOKIE, cookie + "; XSRF-TOKEN=rt-csrf")
                .header("X-XSRF-TOKEN", "rt-csrf")
                .POST(HttpRequest.BodyPublishers.noBody())
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(logout.statusCode()).as(logout.body()).isEqualTo(200);

        assertThat(lifecycle.closed.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    @DisplayName("a role change closes the user's sockets so they re-authorize on reconnect")
    void accessChangeClosesTheSocket() throws Exception {
        Lifecycle staffLifecycle = new Lifecycle();
        Lifecycle guestLifecycle = new Lifecycle();
        connect(login(staff), ALLOWED_ORIGIN, staffLifecycle);
        connect(login(guest), ALLOWED_ORIGIN, guestLifecycle);

        userService.announceAccessChange(staff.getId(), "role STAFF -> USER");

        assertThat(staffLifecycle.closed.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        assertThat(guestLifecycle.closed.await(500, TimeUnit.MILLISECONDS)).isFalse();
    }

    @Test
    @DisplayName("@Scheduled jobs keep their own scheduler, not the broker's heartbeat scheduler")
    void scheduledJobsDoNotRunOnTheBrokerScheduler() {
        ScheduledTaskRegistrar registrar = (ScheduledTaskRegistrar) ReflectionTestUtils.getField(
                applicationContext.getBean(ScheduledAnnotationBeanPostProcessor.class), "registrar");
        assertThat(registrar).isNotNull();
        // Spring 6.1+: @Scheduled goes through a router that resolves the default scheduler
        // by type, falling back to the bean named "taskScheduler" when several exist.
        assertThat(registrar.getScheduler()).isInstanceOf(TaskSchedulerRouter.class);
        Object resolved = ReflectionTestUtils.invokeMethod(registrar.getScheduler(), "determineDefaultScheduler");
        assertThat(resolved).isSameAs(applicationContext.getBean("taskScheduler"));
        assertThat(resolved).isNotSameAs(applicationContext.getBean("messageBrokerTaskScheduler"));
    }

    // ---------------------------------------------------------------- helpers

    private String base() {
        return "http://localhost:" + port;
    }

    /** Signs in through the real endpoint and returns the "JSESSIONID=..." cookie pair. */
    private String login(User user) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("username", user.getUsername(), "password", PASSWORD));
        HttpResponse<String> res = http.send(HttpRequest.newBuilder(URI.create(base() + "/api/v1/auth/login"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(res.statusCode()).as(res.body()).isEqualTo(200);
        return res.headers().allValues("set-cookie").stream()
                .filter(c -> c.startsWith("JSESSIONID="))
                .map(c -> c.substring(0, c.indexOf(';') > 0 ? c.indexOf(';') : c.length()))
                .reduce((first, second) -> second)
                .orElseThrow(() -> new AssertionError("no session cookie in " + res.headers().map()));
    }

    private StompSession connect(String cookie, String origin, Lifecycle lifecycle) throws Exception {
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        if (cookie != null) {
            headers.add(HttpHeaders.COOKIE, cookie);
        }
        if (origin != null) {
            headers.setOrigin(origin);
        }
        StompSession session = stompClient
                .connectAsync("ws://localhost:" + port + RealtimeDestinations.ENDPOINT, headers, lifecycle)
                .get(WAIT_SECONDS, TimeUnit.SECONDS);
        opened.add(session);
        return session;
    }

    /**
     * Subscribes and waits until the broker has registered the subscription, by
     * pushing probes until one arrives (subscriptions are processed asynchronously).
     */
    private Inbox subscribeUser(StompSession session, User owner, String destination) throws InterruptedException {
        Inbox inbox = new Inbox();
        session.subscribe(destination, inbox);
        String queue = destination.substring(RealtimeDestinations.USER_PREFIX.length());
        inbox.awaitReady(() -> messaging.convertAndSendToUser(String.valueOf(owner.getId()), queue, Inbox.PROBE));
        return inbox;
    }

    private Inbox subscribeTopic(StompSession session, String destination) throws InterruptedException {
        Inbox inbox = new Inbox();
        session.subscribe(destination, inbox);
        inbox.awaitReady(() -> messaging.convertAndSend(destination, Inbox.PROBE));
        return inbox;
    }

    private User user(String username, UserRole role) {
        User u = new User();
        u.setUsername(username);
        u.setEmail(username + "@test.local");
        u.setPasswordHash(passwordEncoder.encode(PASSWORD));
        u.setRole(role);
        u.setEmailVerified(true);
        return userRepository.save(u);
    }

    private Booking booking(User owner) {
        long s = System.nanoTime();
        RoomTypeEntity type = new RoomTypeEntity();
        type.setName("Realtime type " + s);
        type.setDescription("realtime");
        type = roomTypeRepository.save(type);
        Room room = new Room();
        room.setRoomNumber("RT-" + s);
        room.setRoomType(type);
        room.setPricePerNight(BigDecimal.valueOf(1_000_000));
        room.setCapacity(4);
        room.setBedrooms(2);
        room.setIsAvailable(true);
        room = roomRepository.save(room);

        Booking booking = new Booking();
        booking.setUser(owner);
        booking.setRoom(room);
        booking.setCheckInDate(LocalDate.now().plusDays(20));
        booking.setCheckOutDate(LocalDate.now().plusDays(22));
        booking.setStatus(BookingStatus.PENDING_PAYMENT);
        booking.setTotalPrice(BigDecimal.valueOf(2_000_000));
        booking.setGuestName("Realtime guest");
        booking.setGuestEmail("rt@test.local");
        booking.setPaymentDeadline(LocalDateTime.now().plusMinutes(15));
        return bookingRepository.save(booking);
    }

    /** Collects payloads of one subscription; probes only signal readiness. */
    static final class Inbox implements StompFrameHandler {
        static final Map<String, Object> PROBE = Map.of("probe", true);

        private final BlockingQueue<Map<String, Object>> messages = new LinkedBlockingQueue<>();
        private final AtomicBoolean ready = new AtomicBoolean();

        @Override
        public Type getPayloadType(StompHeaders headers) {
            return Map.class;
        }

        @Override
        @SuppressWarnings("unchecked")
        public void handleFrame(StompHeaders headers, Object payload) {
            Map<String, Object> map = (Map<String, Object>) payload;
            if (Boolean.TRUE.equals(map.get("probe"))) {
                ready.set(true);
            } else {
                messages.add(map);
            }
        }

        void awaitReady(Runnable probe) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
            while (!ready.get() && System.nanoTime() < deadline) {
                probe.run();
                Thread.sleep(100);
            }
            assertThat(ready.get()).as("subscription became active").isTrue();
        }

        Map<String, Object> next() throws InterruptedException {
            return messages.poll(WAIT_SECONDS, TimeUnit.SECONDS);
        }

        boolean none() throws InterruptedException {
            return messages.poll(700, TimeUnit.MILLISECONDS) == null;
        }
    }

    /** Records STOMP ERROR frames and the end of the connection. */
    static final class Lifecycle extends StompSessionHandlerAdapter {
        final CountDownLatch errorFrame = new CountDownLatch(1);
        final CountDownLatch closed = new CountDownLatch(1);

        @Override
        public void handleFrame(StompHeaders headers, Object payload) {
            errorFrame.countDown();
        }

        @Override
        public Type getPayloadType(StompHeaders headers) {
            return String.class;
        }

        @Override
        public void handleException(StompSession session, StompCommand command, StompHeaders headers,
                                    byte[] payload, Throwable exception) {
            errorFrame.countDown();
        }

        @Override
        public void handleTransportError(StompSession session, Throwable exception) {
            closed.countDown();
        }
    }
}
