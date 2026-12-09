package com.hsf.hotel.integration.smartlock;

import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.integration.common.ExternalApiAuditService;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/**
 * Smart Lock contactless self check-in service (TTLock OpenAPI + secure local fallback).
 */
@Service
public class SmartLockService {

    private static final Logger log = LoggerFactory.getLogger(SmartLockService.class);
    private static final SecureRandom RNG = new SecureRandom();

    private final String provider;
    private final String clientId;
    private final String accessToken;
    private final WebClient webClient;
    private final BookingAccessCodeRepository codeRepository;
    private final ExternalApiAuditService auditService;

    public SmartLockService(
            @Value("${app.smartlock.provider:mock}") String provider,
            @Value("${app.smartlock.ttlock.client-id:}") String clientId,
            @Value("${app.smartlock.ttlock.access-token:}") String accessToken,
            @Value("${app.smartlock.ttlock.base-url:https://euapi.ttlock.com}") String baseUrl,
            BookingAccessCodeRepository codeRepository,
            ExternalApiAuditService auditService) {
        this.provider = provider;
        this.clientId = clientId;
        this.accessToken = accessToken;
        this.webClient = WebClient.builder().baseUrl(baseUrl).build();
        this.codeRepository = codeRepository;
        this.auditService = auditService;
    }

    public boolean isRealProviderEnabled() {
        return "ttlock".equalsIgnoreCase(provider)
                && clientId != null && !clientId.isBlank()
                && accessToken != null && !accessToken.isBlank();
    }

    @Transactional
    @CircuitBreaker(name = "smartLock", fallbackMethod = "provisionFallback")
    public BookingAccessCode provisionForBooking(Booking booking) {
        var existing = codeRepository.findByBookingIdAndStatus(booking.getId(), "ACTIVE");
        if (!existing.isEmpty()) {
            return existing.get(0);
        }

        LocalDateTime validFrom = booking.getCheckInDate().atTime(14, 0);
        LocalDateTime validTo = booking.getCheckOutDate().atTime(12, 0);
        String pin = String.format("%06d", 100000 + RNG.nextInt(900000));
        String externalId = "MOCK-PIN-" + booking.getId();
        String usedProvider = "MOCK";

        if (isRealProviderEnabled()) {
            long startMs = validFrom.atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant().toEpochMilli();
            long endMs = validTo.atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant().toEpochMilli();
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("clientId", clientId);
            form.add("accessToken", accessToken);
            form.add("lockId", String.valueOf(booking.getRoom().getId()));
            form.add("keyboardPwd", pin);
            form.add("keyboardPwdName", "NV-" + booking.getId());
            form.add("startDate", String.valueOf(startMs));
            form.add("endDate", String.valueOf(endMs));
            form.add("addType", "2");
            form.add("date", String.valueOf(System.currentTimeMillis()));

            @SuppressWarnings("unchecked")
            Map<String, Object> resp = webClient.post()
                    .uri("/v3/keyboardPwd/add")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(BodyInserters.fromFormData(form))
                    .retrieve()
                    .bodyToMono(Map.class)
                    .timeout(Duration.ofSeconds(8))
                    .block();

            externalId = resp != null && resp.get("keyboardPwdId") != null
                    ? String.valueOf(resp.get("keyboardPwdId"))
                    : "TTLOCK-" + booking.getId();
            usedProvider = "TTLOCK";
            auditService.record("TTLOCK", "add_passcode", "OUTBOUND", "SUCCESS", 200, externalId,
                    "Provisioned door PIN for booking #" + booking.getId());
        }

        BookingAccessCode saved = codeRepository.save(new BookingAccessCode(
                booking, booking.getRoom(), usedProvider, externalId, pin, validFrom, validTo));
        log.info("Provisioned {} access code for booking #{}", usedProvider, booking.getId());
        return saved;
    }

    @Transactional
    public int revokeForBooking(Integer bookingId) {
        List<BookingAccessCode> active = codeRepository.findByBookingIdAndStatus(bookingId, "ACTIVE");
        for (BookingAccessCode code : active) {
            code.markRevoked();
            codeRepository.save(code);
        }
        return active.size();
    }

    @SuppressWarnings("unused")
    private BookingAccessCode provisionFallback(Booking booking, Throwable ex) {
        log.warn("SmartLock provider failed for booking #{}; issuing fallback PIN: {}", booking.getId(), ex.getMessage());
        LocalDateTime validFrom = booking.getCheckInDate().atTime(14, 0);
        LocalDateTime validTo = booking.getCheckOutDate().atTime(12, 0);
        String pin = String.format("%06d", 100000 + RNG.nextInt(900000));
        return codeRepository.save(new BookingAccessCode(
                booking, booking.getRoom(), "FALLBACK", "FB-" + booking.getId(), pin, validFrom, validTo));
    }
}
