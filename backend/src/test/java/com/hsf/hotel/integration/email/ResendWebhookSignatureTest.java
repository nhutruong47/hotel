package com.hsf.hotel.integration.email;

import com.hsf.hotel.integration.common.ExternalApiAuditService;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** Svix signatures are checked, and stale deliveries cannot be replayed (ADR-0013). */
class ResendWebhookSignatureTest {

    private static final byte[] KEY = "resend-webhook-signing-key-32byt".getBytes(StandardCharsets.UTF_8);
    private final ResendWebhookApi api = new ResendWebhookApi(
            "whsec_" + Base64.getEncoder().encodeToString(KEY), mock(ExternalApiAuditService.class));

    private static String sign(String id, String ts, String body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(KEY, "HmacSHA256"));
        return "v1," + Base64.getEncoder().encodeToString(
                mac.doFinal((id + "." + ts + "." + body).getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void acceptsAFreshSignedDeliveryAndRejectsTampering() throws Exception {
        String ts = String.valueOf(Instant.now().getEpochSecond());
        String body = "{\"type\":\"email.bounced\"}";
        String sig = sign("msg_1", ts, body);
        assertThat(api.verifySvixSignature(body, "msg_1", ts, sig)).isTrue();
        assertThat(api.verifySvixSignature(body + " ", "msg_1", ts, sig)).isFalse();
    }

    @Test
    void rejectsAReplayedOldDelivery() throws Exception {
        String old = String.valueOf(Instant.now().getEpochSecond() - ResendWebhookApi.TIMESTAMP_TOLERANCE_SECONDS - 60);
        String body = "{\"type\":\"email.delivered\"}";
        assertThat(api.verifySvixSignature(body, "msg_2", old, sign("msg_2", old, body))).isFalse();
    }
}
