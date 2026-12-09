package com.hsf.hotel.integration.captcha;

import com.hsf.hotel.integration.common.ExternalApiAuditService;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.util.Map;

/**
 * Cloudflare Turnstile server-side token verifier.
 * Defaults to disabled so local dev & automated tests pass without external network calls.
 */
@Service
public class TurnstileService {

    private static final Logger log = LoggerFactory.getLogger(TurnstileService.class);

    private final boolean enabled;
    private final String secretKey;
    private final WebClient webClient;
    private final ExternalApiAuditService auditService;

    public TurnstileService(
            @Value("${app.captcha.turnstile.enabled:false}") boolean enabled,
            @Value("${app.captcha.turnstile.secret-key:}") String secretKey,
            @Value("${app.captcha.turnstile.verify-url:https://challenges.cloudflare.com/turnstile/v0/siteverify}") String verifyUrl,
            ExternalApiAuditService auditService) {
        this.enabled = enabled && secretKey != null && !secretKey.isBlank();
        this.secretKey = secretKey;
        this.webClient = WebClient.builder().baseUrl(verifyUrl).build();
        this.auditService = auditService;
        if (this.enabled) {
            log.info("Cloudflare Turnstile anti-bot verification is ENABLED");
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    @CircuitBreaker(name = "turnstile", fallbackMethod = "verifyFallback")
    public boolean verify(String token, String remoteIp, String action) {
        if (!enabled) {
            return true;
        }
        if (token == null || token.isBlank()) {
            return false;
        }

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("secret", secretKey);
        form.add("response", token);
        if (remoteIp != null && !remoteIp.isBlank()) {
            form.add("remoteip", remoteIp);
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> result = webClient.post()
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(BodyInserters.fromFormData(form))
                .retrieve()
                .bodyToMono(Map.class)
                .timeout(Duration.ofSeconds(5))
                .block();

        boolean success = result != null && Boolean.TRUE.equals(result.get("success"));
        auditService.record("TURNSTILE", "verify:" + action, "OUTBOUND",
                success ? "SUCCESS" : "REJECTED", 200, remoteIp,
                "Turnstile verification " + (success ? "passed" : "failed"));
        return success;
    }

    @SuppressWarnings("unused")
    private boolean verifyFallback(String token, String remoteIp, String action, Throwable ex) {
        log.warn("Turnstile verification unreachable (failing open to protect conversion): {}", ex.getMessage());
        auditService.record("TURNSTILE", "verify:" + action, "OUTBOUND", "FALLBACK_OPEN", null, remoteIp,
                "Turnstile unreachable: " + ex.getMessage());
        return true;
    }
}
