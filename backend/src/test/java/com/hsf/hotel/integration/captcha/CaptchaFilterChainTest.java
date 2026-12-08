package com.hsf.hotel.integration.captcha;

import com.hsf.hotel.security.CsrfCookieFilter;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.io.IOException;
import java.io.UncheckedIOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * With Turnstile on, the endpoints marked {@link RequireCaptcha} refuse requests without
 * a valid token (403 CAPTCHA_INVALID, which the frontend recognises), accept a token
 * minted for their action, and the widget's site key is public.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:captchachain;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "app.captcha.turnstile.enabled=true",
        "app.captcha.turnstile.secret-key=real-secret",
        "app.captcha.turnstile.site-key=0x4AAAAAAAchaintest"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CaptchaFilterChainTest {

    private static final FakeSiteverify CLOUDFLARE;
    private static final String XSRF = "captcha-chain-xsrf";

    static {
        try {
            CLOUDFLARE = new FakeSiteverify();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DynamicPropertySource
    static void cloudflare(DynamicPropertyRegistry registry) {
        registry.add("app.captcha.turnstile.verify-url", CLOUDFLARE::url);
    }

    @AfterAll
    static void stopCloudflare() {
        CLOUDFLARE.close();
    }

    @Autowired private MockMvc mockMvc;
    @MockBean private RabbitTemplate rabbitTemplate;

    private static MockHttpServletRequestBuilder register(String username) {
        return post("/api/v1/auth/register")
                .cookie(new Cookie(CsrfCookieFilter.COOKIE_NAME, XSRF))
                .header(CsrfCookieFilter.HEADER_NAME, XSRF)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"Str0ng!Passw0rd\","
                        + "\"email\":\"" + username + "@example.com\",\"fullName\":\"Captcha Guest\"}");
    }

    @Test
    void siteKeyIsPublic() throws Exception {
        mockMvc.perform(get("/api/v1/captcha/config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andExpect(jsonPath("$.data.siteKey").value("0x4AAAAAAAchaintest"));
    }

    @Test
    void registerWithoutATokenIsRefusedWithAMachineReadableCode() throws Exception {
        mockMvc.perform(register("nocaptcha"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("CAPTCHA_INVALID"));
    }

    @Test
    void registerRefusesATokenMintedForTheAiChat() throws Exception {
        mockMvc.perform(register("wrongaction").header(CaptchaAspect.TOKEN_HEADER, "pass:ai_recommend"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("CAPTCHA_INVALID"));
    }

    @Test
    void registerWithAValidTokenGoesThrough() throws Exception {
        int status = mockMvc.perform(register("captchaguest")
                        .header(CaptchaAspect.TOKEN_HEADER, "pass:register")
                        .header("X-Forwarded-For", "203.0.113.50"))
                .andReturn().getResponse().getStatus();

        assertThat(status).isEqualTo(200);
        assertThat(CLOUDFLARE.requests).anySatisfy(sent -> assertThat(sent).containsEntry("response", "pass:register"));
    }

    @Test
    void aiConciergeAlsoNeedsAToken() throws Exception {
        mockMvc.perform(post("/api/v1/ai/recommend")
                        .cookie(new Cookie(CsrfCookieFilter.COOKIE_NAME, XSRF))
                        .header(CsrfCookieFilter.HEADER_NAME, XSRF)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"villa cho 4 người\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("CAPTCHA_INVALID"));
    }
}
