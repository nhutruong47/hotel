package com.hsf.hotel.integration.oauth;

import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One-time nonces for Sign in with Apple (ADR-0013).
 *
 * <p>The browser asks for a nonce before opening Apple's popup and passes it to
 * {@code AppleID.auth.init}; Apple copies it into the ID token's {@code nonce} claim.
 * A token is accepted only if it carries a nonce issued to <em>this</em> HTTP session,
 * and each nonce works once, so an Apple ID token that leaks (logs, a shared device)
 * cannot be replayed from another browser.</p>
 *
 * <p>A few nonces may be pending at once (two tabs, React StrictMode effects); they
 * expire after {@link #TTL}. Kept in the session as a {@code LinkedHashMap} (nonce to
 * issue time), which serialises with the session.</p>
 */
@Component
public class OAuthNonceStore {

    static final String SESSION_KEY = "oauth.nonces";
    static final int MAX_PENDING = 3;
    static final Duration TTL = Duration.ofMinutes(10);

    private final SecureRandom random = new SecureRandom();
    private final Clock clock;

    public OAuthNonceStore() {
        this(Clock.systemUTC());
    }

    OAuthNonceStore(Clock clock) {
        this.clock = clock;
    }

    public String issue(HttpSession session) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        LinkedHashMap<String, Long> pending = pending(session);
        pending.put(nonce, clock.millis());
        Iterator<String> oldest = pending.keySet().iterator();
        while (pending.size() > MAX_PENDING && oldest.hasNext()) {
            oldest.next();
            oldest.remove();
        }
        session.setAttribute(SESSION_KEY, pending);
        return nonce;
    }

    /**
     * Consumes the pending nonce the token's claim refers to. The claim may hold the
     * nonce as issued or its SHA-256 hex digest (the form Apple's native SDKs use).
     *
     * @return false when the session has no such unexpired nonce
     */
    public boolean consume(HttpSession session, String nonceClaim) {
        if (session == null || nonceClaim == null || nonceClaim.isBlank()) {
            return false;
        }
        LinkedHashMap<String, Long> pending = pending(session);
        String match = null;
        for (String nonce : pending.keySet()) {
            if (matches(nonce, nonceClaim)) {
                match = nonce;
                break;
            }
        }
        if (match != null) {
            pending.remove(match);
        }
        session.setAttribute(SESSION_KEY, pending);
        return match != null;
    }

    private LinkedHashMap<String, Long> pending(HttpSession session) {
        LinkedHashMap<String, Long> pending = new LinkedHashMap<>();
        if (session.getAttribute(SESSION_KEY) instanceof Map<?, ?> stored) {
            long oldestValid = clock.millis() - TTL.toMillis();
            stored.forEach((nonce, issuedAt) -> {
                if (nonce instanceof String n && issuedAt instanceof Long t && t >= oldestValid) {
                    pending.put(n, t);
                }
            });
        }
        return pending;
    }

    private static boolean matches(String nonce, String claim) {
        byte[] claimBytes = claim.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(nonce.getBytes(StandardCharsets.UTF_8), claimBytes)
                || MessageDigest.isEqual(sha256Hex(nonce).getBytes(StandardCharsets.UTF_8), claimBytes);
    }

    static String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
