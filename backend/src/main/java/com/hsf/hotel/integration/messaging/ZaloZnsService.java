package com.hsf.hotel.integration.messaging;

import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.integration.common.ExternalApiAuditService;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Zalo Notification Service (ZNS) client for Vietnam hospitality notifications.
 */
@Service
public class ZaloZnsService {

    private static final Logger log = LoggerFactory.getLogger(ZaloZnsService.class);
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final boolean enabled;
    private final String accessToken;
    private final String bookingConfirmedTemplateId;
    private final WebClient webClient;
    private final ExternalApiAuditService auditService;

    public ZaloZnsService(
            @Value("${app.messaging.zalo.enabled:false}") boolean enabled,
            @Value("${app.messaging.zalo.access-token:}") String accessToken,
            @Value("${app.messaging.zalo.template.booking-confirmed:}") String bookingConfirmedTemplateId,
            @Value("${app.messaging.zalo.base-url:https://business.openapi.zalo.me}") String baseUrl,
            ExternalApiAuditService auditService) {
        this.enabled = enabled && accessToken != null && !accessToken.isBlank();
        this.accessToken = accessToken;
        this.bookingConfirmedTemplateId = bookingConfirmedTemplateId;
        this.webClient = WebClient.builder().baseUrl(baseUrl).build();
        this.auditService = auditService;
    }

    public boolean isEnabled() {
        return enabled;
    }

    @CircuitBreaker(name = "zaloZns", fallbackMethod = "sendFallback")
    public boolean sendBookingConfirmed(Booking booking, String accessPin) {
        String phone = normalizeVietnamPhone(booking.getGuestPhone());
        if (phone == null) return false;
        if (!enabled) {
            log.info("[ZALO ZNS DEMO] Booking #{} confirmed notification to {} (pin={})",
                    booking.getId(), phone, accessPin != null ? "******" : "none");
            return false;
        }

        Map<String, Object> templateData = new LinkedHashMap<>();
        templateData.put("booking_code", "NV-" + booking.getId());
        templateData.put("guest_name", booking.getUser() != null ? booking.getUser().getFullName() : "Quý khách");
        templateData.put("villa_name", booking.getRoom() != null ? booking.getRoom().getRoomNumber() : "Nhu Villas");
        templateData.put("check_in", booking.getCheckInDate().format(DATE_FMT));
        templateData.put("check_out", booking.getCheckOutDate().format(DATE_FMT));
        if (accessPin != null && !accessPin.isBlank()) {
            templateData.put("door_pin", accessPin);
        }

        Map<String, Object> body = Map.of(
                "phone", phone,
                "template_id", bookingConfirmedTemplateId,
                "template_data", templateData,
                "tracking_id", "NV-" + booking.getId()
        );

        webClient.post()
                .uri("/message/template")
                .header("access_token", accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .retrieve()
                .bodyToMono(Map.class)
                .timeout(Duration.ofSeconds(8))
                .block();

        auditService.record("ZALO_ZNS", "send_booking_confirmed", "OUTBOUND", "SUCCESS", 200,
                "NV-" + booking.getId(), "Sent ZNS to " + phone);
        return true;
    }

    @SuppressWarnings("unused")
    private boolean sendFallback(Booking booking, String accessPin, Throwable ex) {
        log.warn("Zalo ZNS failed for booking #{}: {}", booking.getId(), ex.getMessage());
        auditService.record("ZALO_ZNS", "send_booking_confirmed", "OUTBOUND", "FAILED", null,
                "NV-" + booking.getId(), ex.getMessage());
        return false;
    }

    public static String normalizeVietnamPhone(String raw) {
        if (raw == null) return null;
        String digits = raw.replaceAll("[^0-9]", "");
        if (digits.isEmpty()) return null;
        if (digits.startsWith("0") && digits.length() >= 9) {
            return "84" + digits.substring(1);
        }
        return digits;
    }
}
