package com.hsf.hotel.integration.payment;

import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.integration.common.ExternalApiAuditService;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * MoMo Payment Gateway AIO v2 (HMAC-SHA256 request signing & IPN verification).
 */
@Service
public class MomoPaymentService {

    private static final Logger log = LoggerFactory.getLogger(MomoPaymentService.class);
    /** MoMo's longest order lifetime, in minutes. */
    static final int MAX_EXPIRE_MINUTES = 1440;

    private final String partnerCode;
    private final String accessKey;
    private final String secretKey;
    private final String endpoint;
    private final String redirectUrl;
    private final String ipnUrl;
    private final WebClient webClient;
    private final ExternalApiAuditService auditService;
    private final int minExpireMinutes;

    public MomoPaymentService(String partnerCode, String accessKey, String secretKey, String endpoint,
                              String baseUrl, ExternalApiAuditService auditService) {
        this(partnerCode, accessKey, secretKey, endpoint, baseUrl, 1, auditService);
    }

    @Autowired
    public MomoPaymentService(
            @Value("${app.payment.momo.partner-code:}") String partnerCode,
            @Value("${app.payment.momo.access-key:}") String accessKey,
            @Value("${app.payment.momo.secret-key:}") String secretKey,
            @Value("${app.payment.momo.endpoint:https://test-payment.momo.vn/v2/gateway/api/create}") String endpoint,
            @Value("${app.base-url:http://localhost:5173}") String baseUrl,
            @Value("${app.payment.momo.min-expire-minutes:1}") int minExpireMinutes,
            ExternalApiAuditService auditService) {
        this.minExpireMinutes = Math.max(1, Math.min(minExpireMinutes, MAX_EXPIRE_MINUTES));
        this.partnerCode = partnerCode;
        this.accessKey = accessKey;
        this.secretKey = secretKey;
        this.endpoint = endpoint;
        String cleanBase = baseUrl.replaceAll("/+$", "");
        this.redirectUrl = cleanBase + "/booking/success?gateway=momo";
        this.ipnUrl = cleanBase + "/api/v1/payments/webhook/momo";
        this.webClient = WebClient.builder().build();
        this.auditService = auditService;
    }

    public boolean isConfigured() {
        return partnerCode != null && !partnerCode.isBlank()
                && accessKey != null && !accessKey.isBlank()
                && secretKey != null && !secretKey.isBlank();
    }

    @CircuitBreaker(name = "momoPayment", fallbackMethod = "createFallback")
    public Map<String, Object> createPayment(Booking booking) {
        BigDecimal amount = booking.getTotalPrice() != null ? booking.getTotalPrice() : BigDecimal.ZERO;
        long amountLong = amount.longValue();
        String orderId = "NV-" + booking.getId() + "-" + System.currentTimeMillis();
        String requestId = orderId;
        String orderInfo = "Thanh toan dat phong Nhu Villas #" + booking.getId();
        String requestType = "captureWallet";
        String extraData = "";

        if (!isConfigured()) {
            return Map.of(
                    "configured", false,
                    "gateway", "MOMO",
                    "orderId", orderId,
                    "payUrl", redirectUrl + "&mock=true&bookingId=" + booking.getId()
            );
        }

        String rawSignature = "accessKey=" + accessKey
                + "&amount=" + amountLong
                + "&extraData=" + extraData
                + "&ipnUrl=" + ipnUrl
                + "&orderId=" + orderId
                + "&orderInfo=" + orderInfo
                + "&partnerCode=" + partnerCode
                + "&redirectUrl=" + redirectUrl
                + "&requestId=" + requestId
                + "&requestType=" + requestType;

        String signature = hmacSha256(secretKey, rawSignature);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("partnerCode", partnerCode);
        body.put("accessKey", accessKey);
        body.put("requestId", requestId);
        body.put("amount", amountLong);
        body.put("orderId", orderId);
        body.put("orderInfo", orderInfo);
        body.put("redirectUrl", redirectUrl);
        body.put("ipnUrl", ipnUrl);
        body.put("extraData", extraData);
        body.put("requestType", requestType);
        body.put("signature", signature);
        body.put("lang", "vi");
        // Not part of the signature. Without it MoMo keeps the link open for its default lifetime,
        // long after the hold has released the villa (ADR-0013).
        Integer expireMinutes = expireMinutes(LocalDateTime.now(), booking.getHoldExpiresAt(), minExpireMinutes);
        if (expireMinutes != null) {
            body.put("orderExpireTime", expireMinutes);
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> resp = webClient.post()
                .uri(endpoint)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .retrieve()
                .bodyToMono(Map.class)
                .timeout(Duration.ofSeconds(10))
                .block();

        Object resultCode = resp != null ? resp.get("resultCode") : null;
        Object payUrl = resp != null ? resp.get("payUrl") : null;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("configured", true);
        out.put("gateway", "MOMO");
        out.put("orderId", orderId);
        if (!"0".equals(String.valueOf(resultCode)) || payUrl == null || String.valueOf(payUrl).isBlank()) {
            // A business refusal (bad parameter, duplicate order...): visible in the audit log,
            // but not an outage, so it must not trip the circuit breaker.
            String reason = "resultCode " + resultCode + ": " + (resp != null ? resp.get("message") : "no response");
            log.warn("MoMo refused payment {} for booking #{} ({})", orderId, booking.getId(), reason);
            auditService.record("MOMO", "create_payment", "OUTBOUND", "FAILED", 200, orderId,
                    "MoMo refused booking #" + booking.getId() + ", " + reason);
            out.put("payUrl", null);
            out.put("error", "MoMo từ chối tạo giao dịch");
            return out;
        }
        auditService.record("MOMO", "create_payment", "OUTBOUND", "SUCCESS", 200, orderId,
                "Created MoMo payment for booking #" + booking.getId()
                        + (expireMinutes != null ? ", expires in " + expireMinutes + " min" : ""));
        out.put("payUrl", payUrl);
        out.put("qrCodeUrl", resp.get("qrCodeUrl"));
        return out;
    }

    /**
     * Minutes left on the booking hold, for MoMo's {@code orderExpireTime}: rounded down so the
     * link never outlives the hold, at least {@code floor} (MoMo's accepted minimum is not
     * documented where we could read it; raise app.payment.momo.min-expire-minutes if MoMo
     * refuses short lifetimes), at most a day. Null when the booking has no hold deadline.
     */
    static Integer expireMinutes(LocalDateTime now, LocalDateTime holdExpiresAt, int floor) {
        if (holdExpiresAt == null) {
            return null;
        }
        long minutes = Duration.between(now, holdExpiresAt).toMinutes();
        return (int) Math.max(floor, Math.min(minutes, MAX_EXPIRE_MINUTES));
    }

    public boolean verifyIpnSignature(Map<String, Object> payload) {
        if (!isConfigured() || payload == null) return false;
        String supplied = payload.get("signature") != null ? String.valueOf(payload.get("signature")) : "";
        if (supplied.isBlank()) return false;
        String raw = "accessKey=" + accessKey
                + "&amount=" + str(payload.get("amount"))
                + "&extraData=" + str(payload.get("extraData"))
                + "&message=" + str(payload.get("message"))
                + "&orderId=" + str(payload.get("orderId"))
                + "&orderInfo=" + str(payload.get("orderInfo"))
                + "&orderType=" + str(payload.get("orderType"))
                + "&partnerCode=" + str(payload.get("partnerCode"))
                + "&payType=" + str(payload.get("payType"))
                + "&requestId=" + str(payload.get("requestId"))
                + "&responseTime=" + str(payload.get("responseTime"))
                + "&resultCode=" + str(payload.get("resultCode"))
                + "&transId=" + str(payload.get("transId"));
        String expected = hmacSha256(secretKey, raw);
        return MessageDigest.isEqual(
                expected.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8),
                supplied.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
    }

    @SuppressWarnings("unused")
    private Map<String, Object> createFallback(Booking booking, Throwable ex) {
        log.error("MoMo payment creation failed for booking #{}: {}", booking.getId(), ex.getMessage());
        auditService.record("MOMO", "create_payment", "OUTBOUND", "FAILED", null,
                String.valueOf(booking.getId()), ex.getMessage());
        return Map.of("configured", true, "gateway", "MOMO", "error", "MoMo tạm thời gián đoạn");
    }

    private static String str(Object v) { return v == null ? "" : String.valueOf(v); }

    static String hmacSha256(String key, String data) {
        try {
            Mac hmac = Mac.getInstance("HmacSHA256");
            hmac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] bytes = hmac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA256 error", e);
        }
    }
}
