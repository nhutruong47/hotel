package com.hsf.hotel.integration.oauth;

import com.hsf.hotel.security.CsrfCookieFilter;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The Apple button asks for a nonce before the guest is signed in: the endpoint must be
 * public, still CSRF-protected (it creates a session), never cached, and the nonce must
 * land in the session that later posts the Apple ID token.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:oauthnoncechain;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "app.oauth.apple.client-id=com.nhuvillas.web"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class OAuthNonceFilterChainTest {

    private static final String NONCE = "/api/v1/auth/oauth/nonce";
    private static final String XSRF = "nonce-chain-xsrf-token";

    @Autowired private MockMvc mockMvc;
    @Autowired private OAuthNonceStore nonceStore;
    @MockBean private RabbitTemplate rabbitTemplate;

    @Test
    void anonymousBrowserGetsANonceBoundToItsSession() throws Exception {
        MockHttpSession session = new MockHttpSession();
        MvcResult result = mockMvc.perform(post(NONCE)
                        .session(session)
                        .cookie(new Cookie(CsrfCookieFilter.COOKIE_NAME, XSRF))
                        .header(CsrfCookieFilter.HEADER_NAME, XSRF))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nonce").isString())
                .andReturn();

        assertThat(result.getResponse().getHeader("Cache-Control")).contains("no-store");
        String nonce = com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(), "$.data.nonce");
        assertThat(nonceStore.consume(session, nonce)).isTrue();
    }

    @Test
    void nonceRequestsWithoutTheCsrfHeaderAreRefused() throws Exception {
        mockMvc.perform(post(NONCE).cookie(new Cookie(CsrfCookieFilter.COOKIE_NAME, XSRF)))
                .andExpect(status().isForbidden());
    }

    @Test
    void providersEndpointPublishesTheAppleServicesId() throws Exception {
        mockMvc.perform(get("/api/v1/auth/oauth/providers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.apple").value(true))
                .andExpect(jsonPath("$.data.appleClientId").value("com.nhuvillas.web"));
    }
}
