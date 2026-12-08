package com.hsf.hotel.integration.captcha;

import com.hsf.hotel.integration.common.ExternalApiAuditService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** ADR-0013: Turnstile is enforced only when the widget can be rendered, and per action. */
class TurnstileServiceTest {

    private static final String SITE_KEY = "0x4AAAAAAAsmoketest";
    private FakeSiteverify cloudflare;
    private TurnstileService turnstile;

    @BeforeEach
    void setUp() throws Exception {
        cloudflare = new FakeSiteverify();
        turnstile = new TurnstileService(true, "real-secret", SITE_KEY, cloudflare.url(),
                Mockito.mock(ExternalApiAuditService.class));
    }

    @AfterEach
    void tearDown() {
        cloudflare.close();
    }

    @Test
    void staysOffUnlessTheFrontendCanRenderTheWidget() {
        ExternalApiAuditService audit = Mockito.mock(ExternalApiAuditService.class);
        var noSiteKey = new TurnstileService(true, "real-secret", "", cloudflare.url(), audit);
        var noSecret = new TurnstileService(true, "", SITE_KEY, cloudflare.url(), audit);
        var flagOff = new TurnstileService(false, "real-secret", SITE_KEY, cloudflare.url(), audit);

        for (TurnstileService off : new TurnstileService[]{noSiteKey, noSecret, flagOff}) {
            assertThat(off.isEnabled()).isFalse();
            assertThat(off.siteKey()).isNull();
            assertThat(off.verify(null, "203.0.113.9", "register")).isTrue();
        }
        assertThat(cloudflare.requests).isEmpty();
        assertThat(turnstile.isEnabled()).isTrue();
        assertThat(turnstile.siteKey()).isEqualTo(SITE_KEY);
    }

    @Test
    void acceptsATokenMintedForThisActionAndForwardsSecretAndVisitorIp() {
        assertThat(turnstile.verify("pass:register", "203.0.113.9", "register")).isTrue();

        Map<String, String> sent = cloudflare.requests.get(0);
        assertThat(sent).containsEntry("secret", "real-secret")
                .containsEntry("response", "pass:register")
                .containsEntry("remoteip", "203.0.113.9");
    }

    @Test
    void refusesATokenMintedForAnotherAction() {
        assertThat(turnstile.verify("pass:ai_recommend", "203.0.113.9", "register")).isFalse();
    }

    @Test
    void acceptsTestKeyResultsThatCarryNoAction() {
        assertThat(turnstile.verify("pass", "203.0.113.9", "register")).isTrue();
    }

    @Test
    void refusesFailedMissingAndOversizedTokens() {
        assertThat(turnstile.verify("forged", "203.0.113.9", "register")).isFalse();
        int calls = cloudflare.requests.size();

        assertThat(turnstile.verify(null, "203.0.113.9", "register")).isFalse();
        assertThat(turnstile.verify(" ", "203.0.113.9", "register")).isFalse();
        assertThat(turnstile.verify("x".repeat(TurnstileService.MAX_TOKEN_LENGTH + 1), "203.0.113.9", "register"))
                .isFalse();
        assertThat(cloudflare.requests).as("junk never reaches Cloudflare").hasSize(calls);
    }

    @Test
    void configEndpointPublishesTheSiteKeyOnlyWhileEnforcing() {
        Map<String, Object> on = new CaptchaConfigApi(turnstile).config().getBody().getData();
        assertThat(on).containsEntry("enabled", true).containsEntry("siteKey", SITE_KEY);

        var off = new TurnstileService(true, "real-secret", "", cloudflare.url(),
                Mockito.mock(ExternalApiAuditService.class));
        assertThat(new CaptchaConfigApi(off).config().getBody().getData())
                .containsEntry("enabled", false).containsEntry("siteKey", null);
    }
}
