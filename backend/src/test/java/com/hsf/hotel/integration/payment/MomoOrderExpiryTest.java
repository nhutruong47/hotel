package com.hsf.hotel.integration.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.integration.common.ExternalApiAuditService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * ADR-0013: a MoMo checkout link expires with the booking hold ({@code orderExpireTime},
 * minutes, outside the signature), and a MoMo refusal is audited instead of logged as success.
 * MoMo is played by a local HTTP server that records each create request.
 */
class MomoOrderExpiryTest {

    private static final String SECRET = "MOMOSECRET";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final List<Map<String, Object>> requests = new CopyOnWriteArrayList<>();
    private volatile String reply = "{\"resultCode\":0,\"message\":\"Thành công.\",\"payUrl\":\"https://test-payment.momo.vn/pay/abc\"}";
    private HttpServer server;
    private ExternalApiAuditService audit;
    private Booking booking;

    @BeforeEach
    void startFakeMomo() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v2/gateway/api/create", exchange -> {
            @SuppressWarnings("unchecked")
            Map<String, Object> body = JSON.readValue(exchange.getRequestBody(), Map.class);
            requests.add(body);
            byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        audit = mock(ExternalApiAuditService.class);

        booking = new Booking();
        booking.setId(42);
        booking.setTotalPrice(new BigDecimal("4500000"));
    }

    @AfterEach
    void stopFakeMomo() {
        server.stop(0);
    }

    private MomoPaymentService momo(int minExpireMinutes) {
        String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/v2/gateway/api/create";
        return new MomoPaymentService("MOMOTEST", "ACCESS", SECRET, endpoint, "https://villas.example",
                minExpireMinutes, audit);
    }

    @Test
    void linkExpiresWithTheHoldAndTheSignatureIsUnchanged() {
        booking.setHoldExpiresAt(LocalDateTime.now().plusMinutes(10).plusSeconds(30));

        Map<String, Object> res = momo(1).createPayment(booking);

        assertThat(res).containsEntry("payUrl", "https://test-payment.momo.vn/pay/abc");
        Map<String, Object> sent = requests.get(0);
        assertThat(sent).containsEntry("orderExpireTime", 10).containsEntry("requestType", "captureWallet");
        String raw = "accessKey=ACCESS&amount=4500000&extraData=&ipnUrl=https://villas.example/api/v1/payments/webhook/momo"
                + "&orderId=" + sent.get("orderId") + "&orderInfo=" + sent.get("orderInfo") + "&partnerCode=MOMOTEST"
                + "&redirectUrl=https://villas.example/booking/success?gateway=momo&requestId=" + sent.get("requestId")
                + "&requestType=captureWallet";
        assertThat(sent.get("signature")).isEqualTo(MomoPaymentService.hmacSha256(SECRET, raw));
        verify(audit).record(eq("MOMO"), eq("create_payment"), eq("OUTBOUND"), eq("SUCCESS"), eq(200),
                anyString(), contains("expires in 10 min"));
    }

    @Test
    void configuredFloorAppliesWhenLittleOfTheHoldIsLeft() {
        booking.setHoldExpiresAt(LocalDateTime.now().plusMinutes(3));

        momo(10).createPayment(booking);

        assertThat(requests.get(0)).containsEntry("orderExpireTime", 10);
    }

    @Test
    void bookingWithoutHoldKeepsMomoDefault() {
        momo(1).createPayment(booking);

        assertThat(requests.get(0)).doesNotContainKey("orderExpireTime");
    }

    @Test
    void momoRefusalIsAuditedAndReturnsNoLink() {
        booking.setHoldExpiresAt(LocalDateTime.now().plusMinutes(8));
        reply = "{\"resultCode\":20,\"message\":\"Bad format request.\"}";

        Map<String, Object> res = momo(1).createPayment(booking);

        assertThat(res.get("payUrl")).isNull();
        assertThat(res).containsKey("error");
        verify(audit).record(eq("MOMO"), eq("create_payment"), eq("OUTBOUND"), eq("FAILED"), eq(200),
                anyString(), contains("resultCode 20: Bad format request."));
        verify(audit, never()).record(anyString(), anyString(), anyString(), eq("SUCCESS"), eq(200), anyString(), anyString());
    }

    @Test
    void lifetimeIsRoundedDownAndBounded() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 9, 10, 0, 0);
        assertThat(MomoPaymentService.expireMinutes(now, now.plusMinutes(9).plusSeconds(59), 1)).isEqualTo(9);
        assertThat(MomoPaymentService.expireMinutes(now, now.plusSeconds(30), 1)).isEqualTo(1);
        assertThat(MomoPaymentService.expireMinutes(now, now.plusMinutes(3), 10)).isEqualTo(10);
        assertThat(MomoPaymentService.expireMinutes(now, now.plusDays(3), 1)).isEqualTo(MomoPaymentService.MAX_EXPIRE_MINUTES);
        assertThat(MomoPaymentService.expireMinutes(now, null, 1)).isNull();
    }
}
