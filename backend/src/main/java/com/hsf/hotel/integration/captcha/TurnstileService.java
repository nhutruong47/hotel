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
import java.util.regex.Pattern;

/**
 * Cloudflare Turnstile server-side token verifier (ADR-0013).
 *
 * <p>Verification is on only when the flag, the secret key <em>and</em> the site key are
 * all set: the frontend renders the widget with the site key served by
 * {@link CaptchaConfigApi}, so the backend never demands a token the browser cannot
 * produce. Defaults to off so local dev and automated tests need no network.</p>
 */
@Service
public class TurnstileService {

    private static final Logger log = LoggerFactory.getLogger(TurnstileService.class);

    /** Cloudflare's limit; longer values are not tokens and are refused without a call. */
    static final int MAX_TOKEN_LENGTH = 2048;

    /** Cloudflare's published test secrets (always pass / always fail / already spent). */
    private static final Pattern TEST_SECRET = Pattern.compile("[123]x0{30,}AA");

    private final boolean enabled;
    private final String secretKey;
    private final String siteKey;
    private final WebClient webClient;
    private final ExternalApiAuditService auditService;

    public TurnstileService(
            @Value("${app.captcha.turnstile.enabled:false}") boolean enabled,
            @Value("${app.captcha.turnstile.secret-key:}") String secretKey,
            @Value("${app.captcha.turnstile.site-key:}") String siteKey,
            @Value("${app.captcha.turnstile.verify-url:https://challenges.cloudflare.com/turnstile/v0/siteverify}") String verifyUrl,
            ExternalApiAuditService auditService) {
        boolean hasSecret = secretKey != null && !secretKey.isBlank();
        boolean hasSiteKey = siteKey != null && !siteKey.isBlank();
        this.enabled = enabled && hasSecret && hasSiteKey;
        this.secretKey = hasSecret ? secretKey.trim() : "";
        this.siteKey = hasSiteKey ? siteKey.trim() : null;
        this.webClient = WebClient.builder().baseUrl(verifyUrl).build();
        this.auditService = auditService;
        if (this.enabled) {
            log.info("Cloudflare Turnstile anti-bot verification is ENABLED");
            if (TEST_SECRET.matcher(this.secretKey).matches()) {
                log.warn("TURNSTILE_SECRET_KEY is one of Cloudflare's public test secrets: "
                        + "it does not stop bots. Use the real secret outside dev/staging.");
            }
        } else if (enabled) {
            log.warn("TURNSTILE_ENABLED=true but {} is missing: Turnstile verification stays OFF",
                    hasSecret ? "TURNSTILE_SITE_KEY" : "TURNSTILE_SECRET_KEY");
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    /** The public site key the widget needs, or {@code null} while verification is off. */
    public String siteKey() {
        return enabled ? siteKey : null;
    }

    /**
     * @param action the action the widget was rendered with. A token minted for another
     *               action is refused. Cloudflare's test keys return no action at all, so
     *               a missing action is accepted.
     */
    @CircuitBreaker(name = "turnstile", fallbackMethod = "verifyFallback")
    public boolean verify(String token, String remoteIp, String action) {
        if (!enabled) {
            return true;
        }
        if (token == null || token.isBlank() || token.length() > MAX_TOKEN_LENGTH) {
            return false; // not audited: junk requests must not turn into database writes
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

        boolean passed = result != null && Boolean.TRUE.equals(result.get("success"));
        Object returnedAction = result != null ? result.get("action") : null;
        boolean actionMatches = returnedAction == null || "".equals(returnedAction) || returnedAction.equals(action);
        boolean success = passed && actionMatches;
        String summary;
        if (success) {
            summary = "Turnstile verification passed";
        } else if (passed) {
            summary = "Token minted for action '" + returnedAction + "'";
        } else {
            summary = "Turnstile verification failed: " + (result != null ? result.get("error-codes") : "empty response");
        }
        auditService.record("TURNSTILE", "verify:" + action, "OUTBOUND",
                success ? "SUCCESS" : "REJECTED", 200, remoteIp, summary);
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
