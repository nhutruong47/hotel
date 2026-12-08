package com.hsf.hotel.integration.email;

import com.hsf.hotel.config.ApiPaths;
import com.hsf.hotel.config.ApiResponse;
import com.hsf.hotel.config.ErrorCodes;
import com.hsf.hotel.exception.ApiException;
import com.hsf.hotel.integration.common.ExternalApiAuditService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Map;

/**
 * Resend webhook receiver for email delivery / bounce / complaint events (Svix HMAC-SHA256).
 */
@com.hsf.hotel.config.ApiController
@RequestMapping(ApiPaths.V1 + "/webhooks/email")
public class ResendWebhookApi {

    private static final Logger log = LoggerFactory.getLogger(ResendWebhookApi.class);
    static final long TIMESTAMP_TOLERANCE_SECONDS = 300;

    private final String webhookSecret;
    private final ExternalApiAuditService auditService;

    public ResendWebhookApi(
            @Value("${app.email.resend.webhook-secret:}") String webhookSecret,
            ExternalApiAuditService auditService) {
        this.webhookSecret = webhookSecret;
        this.auditService = auditService;
    }

    @PostMapping("/resend")
    public ResponseEntity<ApiResponse<Map<String, Object>>> handleResendWebhook(
            @RequestBody String rawPayload,
            @RequestHeader(value = "svix-id", required = false) String svixId,
            @RequestHeader(value = "svix-timestamp", required = false) String svixTimestamp,
            @RequestHeader(value = "svix-signature", required = false) String svixSignature) {

        if (webhookSecret == null || webhookSecret.isBlank()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "RESEND_WEBHOOK_NOT_CONFIGURED",
                    "Resend webhook secret is not configured");
        }
        if (!verifySvixSignature(rawPayload, svixId, svixTimestamp, svixSignature)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHORIZED,
                    "Invalid Resend webhook signature");
        }

        auditService.record("RESEND", "webhook_event", "INBOUND", "RECEIVED", 200, svixId,
                "Verified Resend webhook payload (" + rawPayload.length() + " bytes)");
        log.info("Processed verified Resend webhook id={}", svixId);
        return ResponseEntity.ok(ApiResponse.ok(Map.of("received", true, "id", svixId != null ? svixId : "")));
    }

    boolean verifySvixSignature(String payload, String svixId, String svixTimestamp, String svixSignature) {
        if (svixId == null || svixTimestamp == null || svixSignature == null) {
            return false;
        }
        try {
            // Replay protection: Svix signs the timestamp; refuse deliveries older/newer than 5 minutes.
            long sentAt = Long.parseLong(svixTimestamp.trim());
            if (Math.abs(java.time.Instant.now().getEpochSecond() - sentAt) > TIMESTAMP_TOLERANCE_SECONDS) {
                log.warn("Resend webhook {} outside the timestamp tolerance", svixId);
                return false;
            }
            String secretPart = webhookSecret.startsWith("whsec_")
                    ? webhookSecret.substring("whsec_".length())
                    : webhookSecret;
            byte[] keyBytes = Base64.getDecoder().decode(secretPart);
            String signedContent = svixId + "." + svixTimestamp + "." + payload;

            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(keyBytes, "HmacSHA256"));
            String expected = Base64.getEncoder().encodeToString(
                    mac.doFinal(signedContent.getBytes(StandardCharsets.UTF_8)));

            for (String candidate : svixSignature.split(" ")) {
                String[] parts = candidate.split(",", 2);
                if (parts.length == 2 && "v1".equals(parts[0])
                        && MessageDigest.isEqual(
                        expected.getBytes(StandardCharsets.UTF_8),
                        parts[1].getBytes(StandardCharsets.UTF_8))) {
                    return true;
                }
            }
            return false;
        } catch (Exception e) {
            log.warn("Svix signature verification error: {}", e.getMessage());
            return false;
        }
    }
}
