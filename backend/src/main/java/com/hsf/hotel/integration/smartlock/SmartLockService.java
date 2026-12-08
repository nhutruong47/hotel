package com.hsf.hotel.integration.smartlock;

import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.exception.ApiException;
import com.hsf.hotel.integration.common.ExternalApiAuditService;
import com.hsf.hotel.integration.common.IntegrationSandboxPolicy;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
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
 * Smart Lock contactless self check-in (TTLock OpenAPI), ADR-0013.
 *
 * <p>A PIN is only ever shown to a guest once the lock itself has accepted it:
 * TTLock reports errors as HTTP 200 with {@code errcode}, so the response is
 * checked, and a provider failure is surfaced instead of inventing a PIN that
 * would not open the door. Revocation deletes the passcode on the lock, not
 * just in our database. The {@code mock} provider is sandbox-only.</p>
 */
@Service
public class SmartLockService {

    private static final Logger log = LoggerFactory.getLogger(SmartLockService.class);
    private static final SecureRandom RNG = new SecureRandom();
    private static final ZoneId HOTEL_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final String provider;
    private final String clientId;
    private final String accessToken;
    private final WebClient webClient;
    private final BookingAccessCodeRepository codeRepository;
    private final ExternalApiAuditService auditService;
    private final IntegrationSandboxPolicy sandboxPolicy;

    @Autowired
    public SmartLockService(
            @Value("${app.smartlock.provider:mock}") String provider,
            @Value("${app.smartlock.ttlock.client-id:}") String clientId,
            @Value("${app.smartlock.ttlock.access-token:}") String accessToken,
            @Value("${app.smartlock.ttlock.base-url:https://euapi.ttlock.com}") String baseUrl,
            BookingAccessCodeRepository codeRepository,
            ExternalApiAuditService auditService,
            IntegrationSandboxPolicy sandboxPolicy) {
        this.provider = provider;
        this.clientId = clientId;
        this.accessToken = accessToken;
        this.webClient = WebClient.builder().baseUrl(baseUrl).build();
        this.codeRepository = codeRepository;
        this.auditService = auditService;
        this.sandboxPolicy = sandboxPolicy;
    }

    public boolean isRealProviderEnabled() {
        return "ttlock".equalsIgnoreCase(provider)
                && clientId != null && !clientId.isBlank()
                && accessToken != null && !accessToken.isBlank();
    }

    /** True when provisioning would produce a usable PIN (real lock) or sandbox mode is allowed. */
    public boolean isUsable() {
        return isRealProviderEnabled() || sandboxPolicy.isSandboxEnabled();
    }

    /**
     * Callers must check {@link #isUsable()} first: an exception thrown here is turned
     * into a 502 by the circuit-breaker fallback.
     */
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

        if (!isRealProviderEnabled()) {
            sandboxPolicy.requireConfiguredOrSandbox(false, "Khóa thông minh");
            BookingAccessCode saved = codeRepository.save(new BookingAccessCode(
                    booking, booking.getRoom(), "MOCK", "MOCK-PIN-" + booking.getId(), pin, validFrom, validTo));
            log.info("Provisioned sandbox (mock) access code for booking #{}", booking.getId());
            return saved;
        }

        String lockId = booking.getRoom() != null ? booking.getRoom().getSmartLockDeviceId() : null;
        if (lockId == null || lockId.isBlank()) {
            throw new ApiException(HttpStatus.CONFLICT, "SMARTLOCK_DEVICE_MISSING",
                    "Villa chưa được gán mã khóa thông minh");
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("clientId", clientId);
        form.add("accessToken", accessToken);
        form.add("lockId", lockId);
        form.add("keyboardPwd", pin);
        form.add("keyboardPwdName", "NV-" + booking.getId());
        form.add("startDate", String.valueOf(validFrom.atZone(HOTEL_ZONE).toInstant().toEpochMilli()));
        form.add("endDate", String.valueOf(validTo.atZone(HOTEL_ZONE).toInstant().toEpochMilli()));
        form.add("addType", "2");
        form.add("date", String.valueOf(System.currentTimeMillis()));

        Map<String, Object> resp = post("/v3/keyboardPwd/add", form);
        Object pwdId = resp.get("keyboardPwdId");
        if (pwdId == null || String.valueOf(pwdId).isBlank()) {
            throw new IllegalStateException("TTLock did not return keyboardPwdId");
        }
        String externalId = String.valueOf(pwdId);
        auditService.record("TTLOCK", "add_passcode", "OUTBOUND", "SUCCESS", 200, externalId,
                "Provisioned door PIN for booking #" + booking.getId());
        BookingAccessCode saved = codeRepository.save(new BookingAccessCode(
                booking, booking.getRoom(), "TTLOCK", externalId, pin, validFrom, validTo));
        log.info("Provisioned TTLock access code for booking #{}", booking.getId());
        return saved;
    }

    /**
     * Revokes every active code of the booking. TTLock codes are deleted on the lock
     * first; a code whose deletion fails stays ACTIVE (and is logged/audited) so it
     * is not silently left working on the door while we report it revoked.
     *
     * @return number of codes actually revoked
     */
    @Transactional
    public int revokeForBooking(Integer bookingId) {
        List<BookingAccessCode> active = codeRepository.findByBookingIdAndStatus(bookingId, "ACTIVE");
        int revoked = 0;
        for (BookingAccessCode code : active) {
            if ("TTLOCK".equals(code.getProvider()) && !deleteOnLock(code)) {
                continue;
            }
            code.markRevoked();
            codeRepository.save(code);
            revoked++;
        }
        return revoked;
    }

    private boolean deleteOnLock(BookingAccessCode code) {
        String lockId = code.getRoom() != null ? code.getRoom().getSmartLockDeviceId() : null;
        try {
            if (!isRealProviderEnabled() || lockId == null || lockId.isBlank()) {
                throw new IllegalStateException("TTLock not configured or villa has no lock id");
            }
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("clientId", clientId);
            form.add("accessToken", accessToken);
            form.add("lockId", lockId);
            form.add("keyboardPwdId", code.getExternalCodeId());
            form.add("deleteType", "2");
            form.add("date", String.valueOf(System.currentTimeMillis()));
            post("/v3/keyboardPwd/delete", form);
            auditService.record("TTLOCK", "delete_passcode", "OUTBOUND", "SUCCESS", 200,
                    code.getExternalCodeId(), "Deleted door PIN for booking #" + code.getBooking().getId());
            return true;
        } catch (Exception e) {
            log.error("Could not delete TTLock passcode {} for booking #{}: {} - revoke it on the lock manually",
                    code.getExternalCodeId(), code.getBooking().getId(), e.getMessage());
            auditService.record("TTLOCK", "delete_passcode", "OUTBOUND", "FAILED", null,
                    code.getExternalCodeId(), e.getMessage());
            return false;
        }
    }

    private Map<String, Object> post(String path, MultiValueMap<String, String> form) {
        @SuppressWarnings("unchecked")
        Map<String, Object> resp = webClient.post()
                .uri(path)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(BodyInserters.fromFormData(form))
                .retrieve()
                .bodyToMono(Map.class)
                .timeout(Duration.ofSeconds(8))
                .block();
        if (resp == null) {
            throw new IllegalStateException("TTLock returned an empty response");
        }
        Object errcode = resp.get("errcode");
        if (errcode != null && !"0".equals(String.valueOf(errcode))) {
            throw new IllegalStateException("TTLock errcode " + errcode + ": " + resp.get("errmsg"));
        }
        return resp;
    }

    @SuppressWarnings("unused")
    private BookingAccessCode provisionFallback(Booking booking, Throwable ex) {
        log.warn("SmartLock provisioning failed for booking #{}: {}", booking.getId(), ex.getMessage());
        auditService.record("TTLOCK", "add_passcode", "OUTBOUND", "FAILED", null,
                String.valueOf(booking.getId()), ex.getMessage());
        if (ex instanceof ApiException apiException) {
            throw apiException;
        }
        throw new ApiException(HttpStatus.BAD_GATEWAY, "SMARTLOCK_UNAVAILABLE",
                "Không cấp được mã mở cửa, vui lòng liên hệ lễ tân");
    }
}
