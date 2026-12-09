package com.hsf.hotel.integration.messaging;

import com.hsf.hotel.integration.common.ExternalApiAuditService;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.util.Map;

/**
 * SMS gateway client (eSMS Vietnam / generic REST SMS) used as fallback when Zalo ZNS is unavailable.
 */
@Service
public class SmsService {

    private static final Logger log = LoggerFactory.getLogger(SmsService.class);

    private final boolean enabled;
    private final String apiKey;
    private final String secretKey;
    private final String brandName;
    private final WebClient webClient;
    private final ExternalApiAuditService auditService;

    public SmsService(
            @Value("${app.messaging.sms.enabled:false}") boolean enabled,
            @Value("${app.messaging.sms.api-key:}") String apiKey,
            @Value("${app.messaging.sms.secret-key:}") String secretKey,
            @Value("${app.messaging.sms.brand-name:NhuVillas}") String brandName,
            @Value("${app.messaging.sms.endpoint:https://rest.esms.vn/MainService.svc/json/SendMultipleMessage_V4_post_json/}") String endpoint,
            ExternalApiAuditService auditService) {
        this.enabled = enabled && apiKey != null && !apiKey.isBlank() && secretKey != null && !secretKey.isBlank();
        this.apiKey = apiKey;
        this.secretKey = secretKey;
        this.brandName = brandName;
        this.webClient = WebClient.builder().baseUrl(endpoint).build();
        this.auditService = auditService;
    }

    public boolean isEnabled() {
        return enabled;
    }

    @CircuitBreaker(name = "smsGateway", fallbackMethod = "sendFallback")
    public boolean sendSms(String phone, String content, String referenceId) {
        if (phone == null || phone.isBlank()) return false;
        if (!enabled) {
            log.info("[SMS DEMO] To {}: {}", phone, content);
            return false;
        }

        Map<String, Object> body = Map.of(
                "ApiKey", apiKey,
                "SecretKey", secretKey,
                "Phone", phone,
                "Content", content,
                "Brandname", brandName,
                "SmsType", "2"
        );

        webClient.post()
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .retrieve()
                .bodyToMono(Map.class)
                .timeout(Duration.ofSeconds(8))
                .block();

        auditService.record("SMS", "send_sms", "OUTBOUND", "SUCCESS", 200, referenceId, "Sent SMS to " + phone);
        return true;
    }

    @SuppressWarnings("unused")
    private boolean sendFallback(String phone, String content, String referenceId, Throwable ex) {
        log.warn("SMS failed to {}: {}", phone, ex.getMessage());
        auditService.record("SMS", "send_sms", "OUTBOUND", "FAILED", null, referenceId, ex.getMessage());
        return false;
    }
}
