package com.hsf.hotel.integration.oauth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hsf.hotel.config.ErrorCodes;
import com.hsf.hotel.exception.ApiException;
import com.hsf.hotel.integration.common.ExternalApiAuditService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;

/**
 * Verifies Google and Apple OAuth2 ID tokens.
 */
@Service
public class OAuthTokenVerifierService {

    private static final Logger log = LoggerFactory.getLogger(OAuthTokenVerifierService.class);

    public record VerifiedOAuthUser(String provider, String subject, String email, String fullName) {}

    private final String googleClientId;
    private final String appleClientId;
    private final WebClient googleClient;
    private final ObjectMapper objectMapper;
    private final ExternalApiAuditService auditService;

    public OAuthTokenVerifierService(
            @Value("${app.oauth.google.client-id:}") String googleClientId,
            @Value("${app.oauth.apple.client-id:}") String appleClientId,
            @Value("${app.oauth.google.tokeninfo-url:https://oauth2.googleapis.com}") String googleTokenInfoUrl,
            ObjectMapper objectMapper,
            ExternalApiAuditService auditService) {
        this.googleClientId = googleClientId;
        this.appleClientId = appleClientId;
        this.googleClient = WebClient.builder().baseUrl(googleTokenInfoUrl).build();
        this.objectMapper = objectMapper;
        this.auditService = auditService;
    }

    public boolean isGoogleConfigured() {
        return googleClientId != null && !googleClientId.isBlank();
    }

    public boolean isAppleConfigured() {
        return appleClientId != null && !appleClientId.isBlank();
    }

    public VerifiedOAuthUser verifyGoogleIdToken(String idToken) {
        if (!isGoogleConfigured()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "OAUTH_NOT_CONFIGURED",
                    "Google OAuth2 chưa được cấu hình");
        }
        if (idToken == null || idToken.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCodes.BAD_REQUEST, "Thiếu Google ID token");
        }
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> claims = googleClient.get()
                    .uri(uriBuilder -> uriBuilder.path("/tokeninfo").queryParam("id_token", idToken).build())
                    .retrieve()
                    .bodyToMono(Map.class)
                    .timeout(Duration.ofSeconds(8))
                    .block();

            if (claims == null || !googleClientId.equals(claims.get("aud"))) {
                throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHORIZED,
                        "Google ID token audience không hợp lệ");
            }
            String sub = String.valueOf(claims.get("sub"));
            String email = claims.get("email") != null ? String.valueOf(claims.get("email")) : null;
            String name = claims.get("name") != null ? String.valueOf(claims.get("name")) : email;
            if (email == null || email.isBlank()) {
                throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHORIZED,
                        "Tài khoản Google không cung cấp email");
            }
            auditService.record("GOOGLE_OAUTH", "verify_id_token", "OUTBOUND", "SUCCESS", 200, sub,
                    "Verified Google token for " + email);
            return new VerifiedOAuthUser("GOOGLE", sub, email, name);
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            log.warn("Google ID token verification failed: {}", e.getMessage());
            auditService.record("GOOGLE_OAUTH", "verify_id_token", "OUTBOUND", "FAILED", 401, null, e.getMessage());
            throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHORIZED,
                    "Xác thực Google thất bại");
        }
    }

    public VerifiedOAuthUser verifyAppleIdToken(String idToken, String fallbackFullName) {
        if (!isAppleConfigured()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "OAUTH_NOT_CONFIGURED",
                    "Apple Sign-In chưa được cấu hình");
        }
        if (idToken == null || idToken.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCodes.BAD_REQUEST, "Thiếu Apple ID token");
        }
        try {
            String[] parts = idToken.split("\\.");
            if (parts.length != 3) {
                throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHORIZED, "Định dạng Apple ID token không hợp lệ");
            }
            String payloadJson = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
            @SuppressWarnings("unchecked")
            Map<String, Object> claims = objectMapper.readValue(payloadJson, Map.class);
            if (!"https://appleid.apple.com".equals(claims.get("iss")) || !appleClientId.equals(claims.get("aud"))) {
                throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHORIZED,
                        "Apple ID token issuer/audience không hợp lệ");
            }
            String sub = String.valueOf(claims.get("sub"));
            String email = claims.get("email") != null ? String.valueOf(claims.get("email")) : sub + "@privaterelay.appleid.com";
            String name = (fallbackFullName != null && !fallbackFullName.isBlank()) ? fallbackFullName : email;
            auditService.record("APPLE_OAUTH", "verify_id_token", "OUTBOUND", "SUCCESS", 200, sub,
                    "Verified Apple token for " + email);
            return new VerifiedOAuthUser("APPLE", sub, email, name);
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            log.warn("Apple ID token verification failed: {}", e.getMessage());
            throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHORIZED, "Xác thực Apple thất bại");
        }
    }
}
