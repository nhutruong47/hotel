package com.hsf.hotel.integration.oauth;

import com.hsf.hotel.config.ErrorCodes;
import com.hsf.hotel.exception.ApiException;
import com.hsf.hotel.integration.common.ExternalApiAuditService;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.KeySourceException;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.proc.DefaultJWTClaimsVerifier;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.net.MalformedURLException;
import java.net.URI;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Verifies Google and Apple OpenID Connect ID tokens (ADR-0013).
 *
 * <p>Every token is checked locally: RS256 signature against the provider's
 * published JWKS (cached, refreshed on unknown {@code kid}), issuer, audience
 * (our client id), expiry, and a provider-verified email. Decoding the payload
 * without the signature check would let anyone mint a token for any email.</p>
 */
@Service
public class OAuthTokenVerifierService {

    private static final Logger log = LoggerFactory.getLogger(OAuthTokenVerifierService.class);

    static final Set<String> GOOGLE_ISSUERS = Set.of("accounts.google.com", "https://accounts.google.com");
    static final Set<String> APPLE_ISSUERS = Set.of("https://appleid.apple.com");
    private static final Set<String> REQUIRED_CLAIMS = Set.of("iss", "sub", "aud", "exp", "iat");

    public record VerifiedOAuthUser(String provider, String subject, String email, String fullName) {}

    private final String googleClientId;
    private final String appleClientId;
    private final JWKSource<SecurityContext> googleKeys;
    private final JWKSource<SecurityContext> appleKeys;
    private final ExternalApiAuditService auditService;

    @Autowired
    public OAuthTokenVerifierService(
            @Value("${app.oauth.google.client-id:}") String googleClientId,
            @Value("${app.oauth.apple.client-id:}") String appleClientId,
            @Value("${app.oauth.google.jwks-url:https://www.googleapis.com/oauth2/v3/certs}") String googleJwksUrl,
            @Value("${app.oauth.apple.jwks-url:https://appleid.apple.com/auth/keys}") String appleJwksUrl,
            ExternalApiAuditService auditService) {
        this(googleClientId, appleClientId, remoteKeys(googleJwksUrl), remoteKeys(appleJwksUrl), auditService);
    }

    /** Test seam: inject in-memory key sets. */
    OAuthTokenVerifierService(String googleClientId, String appleClientId,
                              JWKSource<SecurityContext> googleKeys,
                              JWKSource<SecurityContext> appleKeys,
                              ExternalApiAuditService auditService) {
        this.googleClientId = googleClientId;
        this.appleClientId = appleClientId;
        this.googleKeys = googleKeys;
        this.appleKeys = appleKeys;
        this.auditService = auditService;
    }

    private static JWKSource<SecurityContext> remoteKeys(String url) {
        try {
            // Cached, rate-limited refresh, one retry on network errors.
            return JWKSourceBuilder.<SecurityContext>create(URI.create(url).toURL()).retrying(true).build();
        } catch (MalformedURLException | IllegalArgumentException e) {
            throw new IllegalStateException("Invalid JWKS URL: " + url, e);
        }
    }

    public boolean isGoogleConfigured() {
        return googleClientId != null && !googleClientId.isBlank();
    }

    public boolean isAppleConfigured() {
        return appleClientId != null && !appleClientId.isBlank();
    }

    /**
     * The Google OAuth client id, or {@code null} when Google sign-in is off. Public by
     * design: the browser needs it to render Google's sign-in button.
     */
    public String googleClientId() {
        return isGoogleConfigured() ? googleClientId.trim() : null;
    }

    /** The Apple Services ID, or {@code null} when Apple sign-in is off. Public, like the Google id. */
    public String appleClientId() {
        return isAppleConfigured() ? appleClientId.trim() : null;
    }

    public VerifiedOAuthUser verifyGoogleIdToken(String idToken) {
        if (!isGoogleConfigured()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "OAUTH_NOT_CONFIGURED",
                    "Google OAuth2 chưa được cấu hình");
        }
        JWTClaimsSet claims = verify("GOOGLE", idToken, googleKeys, googleClientId, GOOGLE_ISSUERS);
        String email = verifiedEmail("GOOGLE", claims);
        String name = stringClaim(claims, "name");
        return new VerifiedOAuthUser("GOOGLE", claims.getSubject(), email, name != null ? name : email);
    }

    /**
     * @param nonceAccepted consumes the token's {@code nonce} claim; true only for a nonce
     *                      issued to the caller's session ({@link OAuthNonceStore})
     */
    public VerifiedOAuthUser verifyAppleIdToken(String idToken, String fallbackFullName,
                                                Predicate<String> nonceAccepted) {
        if (!isAppleConfigured()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "OAUTH_NOT_CONFIGURED",
                    "Apple Sign-In chưa được cấu hình");
        }
        JWTClaimsSet claims = verify("APPLE", idToken, appleKeys, appleClientId, APPLE_ISSUERS);
        if (nonceAccepted == null || !nonceAccepted.test(stringClaim(claims, "nonce"))) {
            // Valid Apple token, but not minted for this browser session: replayed or stale.
            auditService.record("APPLE_OAUTH", "verify_nonce", "INBOUND", "REJECTED", 401,
                    claims.getSubject(), "nonce missing or not issued to this session");
            throw new ApiException(HttpStatus.UNAUTHORIZED, "OAUTH_NONCE_INVALID",
                    "Phiên đăng nhập Apple đã hết hạn, vui lòng thử lại");
        }
        String email = verifiedEmail("APPLE", claims);
        String name = fallbackFullName != null && !fallbackFullName.isBlank() ? fallbackFullName.trim() : email;
        return new VerifiedOAuthUser("APPLE", claims.getSubject(), email, name);
    }

    private JWTClaimsSet verify(String provider, String idToken, JWKSource<SecurityContext> keys,
                                String audience, Set<String> issuers) {
        if (idToken == null || idToken.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCodes.BAD_REQUEST, "Thiếu ID token");
        }
        try {
            DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
            // RS256 only: unsigned ("alg":"none") and HMAC tokens are rejected.
            processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, keys));
            processor.setJWTClaimsSetVerifier(new DefaultJWTClaimsVerifier<>(audience, null, REQUIRED_CLAIMS));
            JWTClaimsSet claims = processor.process(idToken, null);
            if (!issuers.contains(claims.getIssuer())) {
                throw new IllegalArgumentException("unexpected issuer " + claims.getIssuer());
            }
            auditService.record(provider + "_OAUTH", "verify_id_token", "INBOUND", "SUCCESS", 200,
                    claims.getSubject(), "Verified " + provider + " ID token");
            return claims;
        } catch (KeySourceException e) {
            log.warn("{} JWKS unavailable: {}", provider, e.getMessage());
            auditService.record(provider + "_OAUTH", "verify_id_token", "INBOUND", "FAILED", 503, null,
                    "JWKS unavailable: " + e.getMessage());
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "OAUTH_PROVIDER_UNAVAILABLE",
                    "Không kết nối được máy chủ xác thực, vui lòng thử lại");
        } catch (Exception e) {
            log.warn("{} ID token rejected: {}", provider, e.getMessage());
            auditService.record(provider + "_OAUTH", "verify_id_token", "INBOUND", "REJECTED", 401, null,
                    e.getMessage());
            throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHORIZED, "Xác thực đăng nhập thất bại");
        }
    }

    /** The account is matched by email, so the provider must vouch for it. */
    private static String verifiedEmail(String provider, JWTClaimsSet claims) {
        String email = stringClaim(claims, "email");
        Object verified = claims.getClaim("email_verified");
        boolean isVerified = Boolean.TRUE.equals(verified) || "true".equalsIgnoreCase(String.valueOf(verified));
        if (email == null || email.isBlank() || !isVerified) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "OAUTH_EMAIL_NOT_VERIFIED",
                    "Tài khoản " + provider + " chưa có email đã xác minh");
        }
        return email.trim();
    }

    private static String stringClaim(JWTClaimsSet claims, String name) {
        Object value = claims.getClaim(name);
        return value != null ? String.valueOf(value) : null;
    }
}
