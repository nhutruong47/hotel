package com.hsf.hotel.integration.oauth;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** ADR-0013: Apple ID tokens must carry a one-time nonce issued to the same session. */
class OAuthNonceStoreTest {

    /** A clock the test can move forward. */
    private static final class TestClock extends Clock {
        private Instant now = Instant.parse("2026-12-08T03:00:00Z");

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private final TestClock clock = new TestClock();
    private final OAuthNonceStore store = new OAuthNonceStore(clock);
    private final MockHttpSession session = new MockHttpSession();

    @Test
    void aNonceWorksOnceAndOnlyInTheSessionItWasIssuedTo() {
        String nonce = store.issue(session);

        assertThat(store.consume(new MockHttpSession(), nonce)).isFalse();
        assertThat(store.consume(session, nonce)).isTrue();
        assertThat(store.consume(session, nonce)).isFalse();
    }

    @Test
    void acceptsTheSha256FormOfTheNonce() {
        String nonce = store.issue(session);

        assertThat(store.consume(session, OAuthNonceStore.sha256Hex(nonce))).isTrue();
        assertThat(store.consume(session, nonce)).as("hashed and raw are the same nonce").isFalse();
    }

    @Test
    void noncesAreLongRandomAndUrlSafe() {
        String a = store.issue(session);
        String b = store.issue(session);

        assertThat(a).isNotEqualTo(b).hasSize(43).matches("[A-Za-z0-9_-]+");
    }

    @Test
    void expiresAfterTenMinutes() {
        String fresh = store.issue(session);
        clock.advance(OAuthNonceStore.TTL.minusSeconds(1));
        assertThat(store.consume(session, fresh)).isTrue();

        String stale = store.issue(session);
        clock.advance(OAuthNonceStore.TTL.plusSeconds(1));
        assertThat(store.consume(session, stale)).isFalse();
    }

    @Test
    void keepsOnlyTheNewestFewPending() {
        List<String> issued = new ArrayList<>();
        for (int i = 0; i < OAuthNonceStore.MAX_PENDING + 2; i++) {
            issued.add(store.issue(session));
        }

        assertThat(store.consume(session, issued.get(0))).isFalse();
        assertThat(store.consume(session, issued.get(1))).isFalse();
        for (String recent : issued.subList(2, issued.size())) {
            assertThat(store.consume(session, recent)).isTrue();
        }
    }

    @Test
    void rejectsMissingInput() {
        store.issue(session);

        assertThat(store.consume(null, "x")).isFalse();
        assertThat(store.consume(session, null)).isFalse();
        assertThat(store.consume(session, " ")).isFalse();
    }
}
