package com.hsf.hotel.integration.email;

import com.hsf.hotel.integration.common.ExternalApiAuditService;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.util.*;

/**
 * Resend Transactional Email API client (https://api.resend.com/emails).
 * Supports HTML emails and base64 PDF attachments (e.g., booking invoices).
 */
@Service
public class ResendEmailClient {

    private static final Logger log = LoggerFactory.getLogger(ResendEmailClient.class);

    private final boolean enabled;
    private final String apiKey;
    private final String fromAddress;
    private final WebClient webClient;
    private final ExternalApiAuditService auditService;

    public ResendEmailClient(
            @Value("${app.email.provider:smtp}") String provider,
            @Value("${app.email.resend.api-key:}") String apiKey,
            @Value("${app.email.from-address:Nhu Villas <noreply@nhu-villas.com>}") String fromAddress,
            @Value("${app.email.resend.base-url:https://api.resend.com}") String baseUrl,
            ExternalApiAuditService auditService) {
        this.apiKey = apiKey;
        this.fromAddress = fromAddress;
        this.auditService = auditService;
        this.enabled = "resend".equalsIgnoreCase(provider) && apiKey != null && !apiKey.isBlank();
        this.webClient = WebClient.builder().baseUrl(baseUrl).build();
        if (this.enabled) {
            log.info("Resend Transactional Email API enabled (from={})", fromAddress);
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    @CircuitBreaker(name = "resendEmail", fallbackMethod = "sendFallback")
    public boolean sendHtml(String to, String subject, String htmlContent,
                            String attachmentFilename, byte[] attachmentBytes) {
        if (!enabled) {
            return false;
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("from", fromAddress);
        body.put("to", List.of(to));
        body.put("subject", subject);
        body.put("html", htmlContent);

        if (attachmentFilename != null && attachmentBytes != null && attachmentBytes.length > 0) {
            body.put("attachments", List.of(Map.of(
                    "filename", attachmentFilename,
                    "content", Base64.getEncoder().encodeToString(attachmentBytes)
            )));
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> resp = webClient.post()
                .uri("/emails")
                .header("Authorization", "Bearer " + apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .retrieve()
                .bodyToMono(Map.class)
                .timeout(Duration.ofSeconds(10))
                .block();

        String messageId = resp != null && resp.get("id") != null ? String.valueOf(resp.get("id")) : "unknown";
        auditService.record("RESEND", "send_email", "OUTBOUND", "SUCCESS", 200, messageId,
                "Sent email '" + subject + "' to " + to);
        log.info("Resend email dispatched id={} to={}", messageId, to);
        return true;
    }

    @SuppressWarnings("unused")
    private boolean sendFallback(String to, String subject, String htmlContent,
                                 String attachmentFilename, byte[] attachmentBytes, Throwable ex) {
        log.error("Resend email failed for {}: {}", to, ex.getMessage());
        auditService.record("RESEND", "send_email", "OUTBOUND", "FAILED", null, null,
                "Failed to send '" + subject + "' to " + to + ": " + ex.getMessage());
        return false;
    }
}
