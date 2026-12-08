package com.hsf.hotel.integration.oauth;

import com.hsf.hotel.exception.ApiException;
import com.hsf.hotel.integration.common.ExternalApiAuditService;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.HttpStatus;

import java.util.Base64;
import java.util.Date;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * ADR-0013: ID tokens are only trusted after RS256 signature, issuer, audience,
 * expiry and verified-email checks. Before the fix an Apple token was accepted
 * by base64-decoding its payload, so anyone could sign in as any email.
 */
class OAuthTokenVerifierServiceTest {

    private static final String GOOGLE_CLIENT = "google-client.apps.googleusercontent.com";
    private static final String APPLE_CLIENT = "com.nhuvillas.web";

    private static RSAKey providerKey;
    private static RSAKey attackerKey;
    private static OAuthTokenVerifierService verifier;

    @BeforeAll
    static void setUp() throws Exception {
        providerKey = new RSAKeyGenerator(2048).keyID("provider-key").generate();
        attackerKey = new RSAKeyGenerator(2048).keyID("provider-key").generate(); // same kid, other key
        ImmutableJWKSet<SecurityContext> keys = new ImmutableJWKSet<>(new JWKSet(providerKey.toPublicJWK()));
        verifier = new OAuthTokenVerifierService(GOOGLE_CLIENT, APPLE_CLIENT, keys, keys,
                Mockito.mock(ExternalApiAuditService.class));
    }

    private static String sign(RSAKey key, Consumer<JWTClaimsSet.Builder> claims) throws Exception {
        JWTClaimsSet.Builder b = new JWTClaimsSet.Builder()
                .issuer("https://accounts.google.com")
                .audience(GOOGLE_CLIENT)
                .subject("110169484474386276334")
                .issueTime(new Date())
                .expirationTime(new Date(System.currentTimeMillis() + 600_000))
                .claim("email", "guest@example.com")
                .claim("email_verified", true)
                .claim("name", "Guest Example");
        claims.accept(b);
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).type(JOSEObjectType.JWT).build(),
                b.build());
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    private static void assertRejected(Runnable call, HttpStatus status) {
        assertThatThrownBy(call::run)
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getStatus()).isEqualTo(status));
    }

    @Test
    void acceptsAGenuineGoogleToken() throws Exception {
        var user = verifier.verifyGoogleIdToken(sign(providerKey, b -> {}));
        assertThat(user.provider()).isEqualTo("GOOGLE");
        assertThat(user.email()).isEqualTo("guest@example.com");
        assertThat(user.subject()).isEqualTo("110169484474386276334");
    }

    @Test
    void rejectsATokenSignedWithAnotherKey() throws Exception {
        String forged = sign(attackerKey, b -> b.claim("email", "admin@nhu-villas.com"));
        assertRejected(() -> verifier.verifyGoogleIdToken(forged), HttpStatus.UNAUTHORIZED);
    }

    @Test
    void rejectsWrongAudienceIssuerOrExpiredTokens() throws Exception {
        String otherApp = sign(providerKey, b -> b.audience("someone-elses-client"));
        String otherIssuer = sign(providerKey, b -> b.issuer("https://evil.example"));
        String expired = sign(providerKey, b -> b.expirationTime(new Date(System.currentTimeMillis() - 3_600_000)));
        assertRejected(() -> verifier.verifyGoogleIdToken(otherApp), HttpStatus.UNAUTHORIZED);
        assertRejected(() -> verifier.verifyGoogleIdToken(otherIssuer), HttpStatus.UNAUTHORIZED);
        assertRejected(() -> verifier.verifyGoogleIdToken(expired), HttpStatus.UNAUTHORIZED);
    }

    @Test
    void rejectsAnUnverifiedGoogleEmail() throws Exception {
        String unverified = sign(providerKey, b -> b.claim("email_verified", false));
        assertRejected(() -> verifier.verifyGoogleIdToken(unverified), HttpStatus.UNAUTHORIZED);
    }

    private static String appleToken(RSAKey key, Consumer<JWTClaimsSet.Builder> claims) throws Exception {
        return sign(key, b -> {
            b.issuer("https://appleid.apple.com").audience(APPLE_CLIENT)
                    .claim("email_verified", "true").claim("nonce", "nonce-issued-to-this-session");
            claims.accept(b);
        });
    }

    private static boolean issuedNonce(String claim) {
        return "nonce-issued-to-this-session".equals(claim);
    }

    @Test
    void appleTokensNeedAValidSignature() throws Exception {
        String genuine = appleToken(providerKey, b -> {});
        assertThat(verifier.verifyAppleIdToken(genuine, "Nguyen Van A", OAuthTokenVerifierServiceTest::issuedNonce)
                .fullName()).isEqualTo("Nguyen Van A");

        // The pre-fix attack: right iss/aud/email in the payload, garbage signature.
        String payload = Base64.getUrlEncoder().withoutPadding().encodeToString(
                ("{\"iss\":\"https://appleid.apple.com\",\"aud\":\"" + APPLE_CLIENT
                        + "\",\"sub\":\"x\",\"email\":\"admin@nhu-villas.com\",\"email_verified\":\"true\"}").getBytes());
        String forged = "eyJhbGciOiJSUzI1NiJ9." + payload + ".c2lnbmF0dXJl";
        assertRejected(() -> verifier.verifyAppleIdToken(forged, null, c -> true), HttpStatus.UNAUTHORIZED);
    }

    @Test
    void appleTokensMustCarryANonceIssuedToThisSession() throws Exception {
        String replayed = appleToken(providerKey, b -> b.claim("nonce", "nonce-from-another-browser"));
        String noNonce = appleToken(providerKey, b -> b.claim("nonce", null));
        for (String token : new String[]{replayed, noNonce}) {
            assertThatThrownBy(() -> verifier.verifyAppleIdToken(token, null, OAuthTokenVerifierServiceTest::issuedNonce))
                    .isInstanceOf(ApiException.class)
                    .satisfies(e -> {
                        assertThat(((ApiException) e).getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
                        assertThat(((ApiException) e).getCode()).isEqualTo("OAUTH_NONCE_INVALID");
                    });
        }
        String genuine = appleToken(providerKey, b -> {});
        assertRejected(() -> verifier.verifyAppleIdToken(genuine, null, null), HttpStatus.UNAUTHORIZED);
    }

    @Test
    void appleNameFallsBackToTheEmailWhenAppleSentNone() throws Exception {
        var user = verifier.verifyAppleIdToken(appleToken(providerKey, b -> {}), "  ",
                OAuthTokenVerifierServiceTest::issuedNonce);
        assertThat(user.provider()).isEqualTo("APPLE");
        assertThat(user.fullName()).isEqualTo("guest@example.com");
    }

    @Test
    void rejectsUnsignedAndHmacTokens() throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer("https://accounts.google.com").audience(GOOGLE_CLIENT).subject("1")
                .issueTime(new Date()).expirationTime(new Date(System.currentTimeMillis() + 600_000))
                .claim("email", "admin@nhu-villas.com").claim("email_verified", true).build();
        String unsigned = new PlainJWT(claims).serialize();
        SignedJWT hmac = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        hmac.sign(new MACSigner("0123456789abcdef0123456789abcdef"));

        assertRejected(() -> verifier.verifyGoogleIdToken(unsigned), HttpStatus.UNAUTHORIZED);
        assertRejected(() -> verifier.verifyGoogleIdToken(hmac.serialize()), HttpStatus.UNAUTHORIZED);
    }

    @Test
    void unconfiguredProvidersAreUnavailable() {
        var off = new OAuthTokenVerifierService("", "", new ImmutableJWKSet<>(new JWKSet()),
                new ImmutableJWKSet<>(new JWKSet()), Mockito.mock(ExternalApiAuditService.class));
        assertRejected(() -> off.verifyGoogleIdToken("x"), HttpStatus.SERVICE_UNAVAILABLE);
        assertRejected(() -> off.verifyAppleIdToken("x", null, c -> true), HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(off.googleClientId()).isNull();
        assertThat(off.appleClientId()).isNull();
    }

    @Test
    void publishesTheClientIdsTheButtonsNeed() {
        assertThat(verifier.googleClientId()).isEqualTo(GOOGLE_CLIENT);
        assertThat(verifier.appleClientId()).isEqualTo(APPLE_CLIENT);
    }
}
