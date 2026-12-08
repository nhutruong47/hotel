package com.hsf.hotel.integration.smartlock;

import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.booking.model.BookingStatus;
import com.hsf.hotel.exception.ApiException;
import com.hsf.hotel.integration.common.ExternalApiAuditService;
import com.hsf.hotel.integration.common.IntegrationSandboxPolicy;
import com.hsf.hotel.room.model.Room;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * ADR-0013: a guest only gets a PIN the lock accepted, on the right lock, and a
 * revoked PIN is removed from the lock. Runs against a local fake TTLock API.
 * (Provisioning is exercised without the Spring proxy, so the circuit-breaker
 * fallback is not involved: errors surface as the raw exception.)
 */
class SmartLockTtlockTest {

    private HttpServer ttlock;
    private final Map<String, String> lastForm = new ConcurrentHashMap<>();
    private volatile String addResponse = "{\"keyboardPwdId\": 555}";
    private volatile String deleteResponse = "{\"errcode\": 0}";
    private BookingAccessCodeRepository repo;
    private SmartLockService service;
    private Booking booking;

    @BeforeEach
    void setUp() throws Exception {
        ttlock = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        ttlock.createContext("/v3/keyboardPwd/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            lastForm.clear();
            for (String pair : body.split("&")) {
                String[] kv = pair.split("=", 2);
                lastForm.put(kv[0], kv.length > 1 ? java.net.URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "");
            }
            lastForm.put("_path", exchange.getRequestURI().getPath());
            byte[] out = (exchange.getRequestURI().getPath().endsWith("/add") ? addResponse : deleteResponse)
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        ttlock.start();

        repo = mock(BookingAccessCodeRepository.class);
        when(repo.findByBookingIdAndStatus(any(), any())).thenReturn(List.of());
        when(repo.save(any(BookingAccessCode.class))).thenAnswer(inv -> inv.getArgument(0));
        service = new SmartLockService("ttlock", "client", "token",
                "http://127.0.0.1:" + ttlock.getAddress().getPort(), repo,
                mock(ExternalApiAuditService.class), new IntegrationSandboxPolicy(false));

        Room room = new Room();
        room.setId(5);
        room.setSmartLockDeviceId("LOCK-998877");
        booking = new Booking();
        booking.setId(101);
        booking.setRoom(room);
        booking.setStatus(BookingStatus.PAID);
        booking.setCheckInDate(LocalDate.of(2026, 12, 20));
        booking.setCheckOutDate(LocalDate.of(2026, 12, 22));
    }

    @AfterEach
    void tearDown() {
        ttlock.stop(0);
    }

    @Test
    void programsThePinOnTheVillasOwnLock() {
        BookingAccessCode code = service.provisionForBooking(booking);

        assertThat(lastForm).containsEntry("lockId", "LOCK-998877").containsEntry("keyboardPwd", code.getPinCode());
        assertThat(code.getProvider()).isEqualTo("TTLOCK");
        assertThat(code.getExternalCodeId()).isEqualTo("555");
    }

    @Test
    void ttlockErrorReportedAsHttp200IsNotTreatedAsSuccess() {
        addResponse = "{\"errcode\": -3008, \"errmsg\": \"lock offline\"}";
        assertThatThrownBy(() -> service.provisionForBooking(booking)).hasMessageContaining("-3008");
        verify(repo, never()).save(any());
    }

    @Test
    void villaWithoutLockIdGetsNoPin() {
        booking.getRoom().setSmartLockDeviceId(null);
        assertThatThrownBy(() -> service.provisionForBooking(booking)).isInstanceOf(ApiException.class);
        verify(repo, never()).save(any());
    }

    @Test
    void revokeDeletesThePasscodeOnTheLock() {
        BookingAccessCode active = new BookingAccessCode(booking, booking.getRoom(), "TTLOCK", "555", "123456",
                booking.getCheckInDate().atTime(14, 0), booking.getCheckOutDate().atTime(12, 0));
        when(repo.findByBookingIdAndStatus(101, "ACTIVE")).thenReturn(List.of(active));

        assertThat(service.revokeForBooking(101)).isEqualTo(1);
        assertThat(lastForm).containsEntry("_path", "/v3/keyboardPwd/delete")
                .containsEntry("keyboardPwdId", "555").containsEntry("lockId", "LOCK-998877");
        assertThat(active.getStatus()).isEqualTo("REVOKED");
    }

    @Test
    void failedDeletionKeepsTheCodeActiveInsteadOfPretending() {
        deleteResponse = "{\"errcode\": -1, \"errmsg\": \"gateway offline\"}";
        BookingAccessCode active = new BookingAccessCode(booking, booking.getRoom(), "TTLOCK", "555", "123456",
                booking.getCheckInDate().atTime(14, 0), booking.getCheckOutDate().atTime(12, 0));
        when(repo.findByBookingIdAndStatus(101, "ACTIVE")).thenReturn(List.of(active));

        assertThat(service.revokeForBooking(101)).isZero();
        assertThat(active.getStatus()).isEqualTo("ACTIVE");
    }

    @Test
    void mockProviderIsUnusableInProduction() {
        SmartLockService mockInProd = new SmartLockService("mock", "", "", "http://127.0.0.1:1", repo,
                mock(ExternalApiAuditService.class), new IntegrationSandboxPolicy(false));
        assertThat(mockInProd.isUsable()).isFalse();
        assertThatThrownBy(() -> mockInProd.provisionForBooking(booking)).isInstanceOf(ApiException.class);
        verify(repo, never()).save(any());
    }
}
