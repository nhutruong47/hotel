package com.hsf.hotel.integration.payment;

import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.integration.common.ExternalApiAuditService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * VNPay Payment Gateway (HMAC-SHA512 payment URL + IPN signature verification).
 */
@Service
public class VnPayService {

    private static final DateTimeFormatter VNP_DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final ZoneId VNP_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    /** VNPay's own checkout window. */
    static final long CHECKOUT_MINUTES = 15;

    private final String tmnCode;
    private final String hashSecret;
    private final String payUrl;
    private final String returnUrl;
    private final ExternalApiAuditService auditService;

    public VnPayService(
            @Value("${app.payment.vnpay.tmn-code:}") String tmnCode,
            @Value("${app.payment.vnpay.hash-secret:}") String hashSecret,
            @Value("${app.payment.vnpay.pay-url:https://sandbox.vnpayment.vn/paymentv2/vpcpay.html}") String payUrl,
            @Value("${app.base-url:http://localhost:5173}") String baseUrl,
            ExternalApiAuditService auditService) {
        this.tmnCode = tmnCode;
        this.hashSecret = hashSecret;
        this.payUrl = payUrl;
        this.returnUrl = baseUrl.replaceAll("/+$", "") + "/booking/success?gateway=vnpay";
        this.auditService = auditService;
    }

    public boolean isConfigured() {
        return tmnCode != null && !tmnCode.isBlank() && hashSecret != null && !hashSecret.isBlank();
    }

    public Map<String, Object> createPaymentUrl(Booking booking, String clientIp) {
        BigDecimal amount = booking.getTotalPrice() != null ? booking.getTotalPrice() : BigDecimal.ZERO;
        String txnRef = "NV-" + booking.getId() + "-" + System.currentTimeMillis();
        if (!isConfigured()) {
            return Map.of(
                    "configured", false,
                    "gateway", "VNPAY",
                    "txnRef", txnRef,
                    "paymentUrl", returnUrl + "&mock=true&bookingId=" + booking.getId()
            );
        }

        ZonedDateTime now = ZonedDateTime.now(VNP_ZONE);
        Map<String, String> params = new TreeMap<>();
        params.put("vnp_Version", "2.1.0");
        params.put("vnp_Command", "pay");
        params.put("vnp_TmnCode", tmnCode);
        params.put("vnp_Amount", String.valueOf(amount.longValue() * 100L));
        params.put("vnp_CurrCode", "VND");
        params.put("vnp_TxnRef", txnRef);
        params.put("vnp_OrderInfo", "Thanh toan dat phong NV-" + booking.getId());
        params.put("vnp_OrderType", "other");
        params.put("vnp_Locale", "vn");
        params.put("vnp_ReturnUrl", returnUrl);
        params.put("vnp_IpAddr", clientIp != null ? clientIp : "127.0.0.1");
        params.put("vnp_CreateDate", now.format(VNP_DATE_FMT));
        params.put("vnp_ExpireDate", expiry(now, booking).format(VNP_DATE_FMT));

        String query = buildCanonicalQuery(params);
        String secureHash = hmacSha512(hashSecret, query);
        String fullUrl = payUrl + "?" + query + "&vnp_SecureHash=" + secureHash;

        auditService.record("VNPAY", "create_payment_url", "OUTBOUND", "SUCCESS", 200, txnRef,
                "Created VNPay checkout URL for booking #" + booking.getId());

        return Map.of(
                "configured", true,
                "gateway", "VNPAY",
                "txnRef", txnRef,
                "paymentUrl", fullUrl
        );
    }

    /**
     * The checkout link must not outlive the booking hold: once the hold expires the room is
     * released, and a payment after that is only recorded for manual refund (ADR-0013).
     */
    static ZonedDateTime expiry(ZonedDateTime now, Booking booking) {
        ZonedDateTime window = now.plusMinutes(CHECKOUT_MINUTES);
        if (booking.getHoldExpiresAt() == null) {
            return window;
        }
        // holdExpiresAt is written with LocalDateTime.now(), i.e. in the JVM's zone.
        ZonedDateTime hold = booking.getHoldExpiresAt().atZone(ZoneId.systemDefault()).withZoneSameInstant(VNP_ZONE);
        return hold.isBefore(window) ? hold : window;
    }

    public boolean verifyIpnSignature(Map<String, String> allParams) {
        if (!isConfigured() || allParams == null) {
            return false;
        }
        String suppliedHash = allParams.get("vnp_SecureHash");
        if (suppliedHash == null || suppliedHash.isBlank()) {
            return false;
        }
        Map<String, String> sorted = new TreeMap<>();
        for (Map.Entry<String, String> entry : allParams.entrySet()) {
            String k = entry.getKey();
            if (!"vnp_SecureHash".equals(k) && !"vnp_SecureHashType".equals(k)
                    && entry.getValue() != null && !entry.getValue().isBlank()) {
                sorted.put(k, entry.getValue());
            }
        }
        String expected = hmacSha512(hashSecret, buildCanonicalQuery(sorted));
        return MessageDigest.isEqual(
                expected.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8),
                suppliedHash.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
    }

    private static String buildCanonicalQuery(Map<String, String> sortedParams) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (Map.Entry<String, String> e : sortedParams.entrySet()) {
            if (!first) sb.append('&');
            first = false;
            sb.append(URLEncoder.encode(e.getKey(), StandardCharsets.US_ASCII))
              .append('=')
              .append(URLEncoder.encode(e.getValue(), StandardCharsets.US_ASCII));
        }
        return sb.toString();
    }

    static String hmacSha512(String key, String data) {
        try {
            Mac hmac = Mac.getInstance("HmacSHA512");
            hmac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
            byte[] bytes = hmac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA512 error", e);
        }
    }
}
