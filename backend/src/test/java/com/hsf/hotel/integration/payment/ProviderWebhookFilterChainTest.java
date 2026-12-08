package com.hsf.hotel.integration.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Gateways and email providers call their webhooks server-to-server: they have no
 * session and no XSRF cookie. A webhook that is public in SecurityConfig but missing
 * from CsrfCookieFilter's exemptions answers 403 to every real callback, so a MoMo
 * payment would never confirm its booking. These requests go through the whole
 * filter chain, which the controller-level tests do not.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:webhookchain;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "app.payment.momo.partner-code=MOMOTEST",
        "app.payment.momo.access-key=ACCESS",
        "app.payment.momo.secret-key=MOMOSECRET"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ProviderWebhookFilterChainTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @MockBean private RabbitTemplate rabbitTemplate;

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/v1/payments/webhook/stripe",
            "/api/v1/payments/webhook/sepay",
            "/api/v1/payments/webhook/momo",
            "/api/v1/webhooks/email/resend"
    })
    void providerWebhooksDoNotNeedACsrfToken(String path) throws Exception {
        MvcResult result = mockMvc.perform(post(path)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContain("CSRF_TOKEN_INVALID");
        assertThat(result.getResponse().getStatus()).isNotEqualTo(403);
    }

    @Test
    void signedMomoIpnIsAcknowledgedThroughTheFullFilterChain() throws Exception {
        Map<String, Object> ipn = new LinkedHashMap<>(Map.of(
                "partnerCode", "MOMOTEST", "orderId", "NV-999999-1733650000000",
                "requestId", "NV-999999-1733650000000", "amount", 4500000L, "orderInfo", "x",
                "orderType", "momo_wallet", "transId", 2909871234L, "resultCode", 0,
                "message", "Successful.", "payType", "qr"));
        ipn.put("responseTime", 1733650001000L);
        ipn.put("extraData", "");
        String raw = "accessKey=ACCESS&amount=4500000&extraData=&message=Successful."
                + "&orderId=NV-999999-1733650000000&orderInfo=x&orderType=momo_wallet&partnerCode=MOMOTEST"
                + "&payType=qr&requestId=NV-999999-1733650000000&responseTime=1733650001000&resultCode=0"
                + "&transId=2909871234";
        ipn.put("signature", MomoPaymentService.hmacSha256("MOMOSECRET", raw));

        int status = mockMvc.perform(post("/api/v1/payments/webhook/momo")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(ipn)))
                .andReturn().getResponse().getStatus();

        // Unknown booking: acknowledged (MoMo stops retrying), nothing recorded.
        assertThat(status).isEqualTo(204);
    }
}
