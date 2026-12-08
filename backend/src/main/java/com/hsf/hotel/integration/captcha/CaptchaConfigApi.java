package com.hsf.hotel.integration.captcha;

import com.hsf.hotel.config.ApiPaths;
import com.hsf.hotel.config.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Tells the frontend whether to render the Turnstile widget and with which site key
 * (ADR-0013). Served at runtime so TURNSTILE_SITE_KEY is a backend setting: no frontend
 * rebuild, and the widget appears exactly when the backend starts demanding tokens.
 */
@com.hsf.hotel.config.ApiController
@RequestMapping(ApiPaths.V1 + "/captcha")
public class CaptchaConfigApi {

    private final TurnstileService turnstileService;

    public CaptchaConfigApi(TurnstileService turnstileService) {
        this.turnstileService = turnstileService;
    }

    @GetMapping("/config")
    public ResponseEntity<ApiResponse<Map<String, Object>>> config() {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("enabled", turnstileService.isEnabled());
        config.put("siteKey", turnstileService.siteKey());
        return ResponseEntity.ok(ApiResponse.ok(config));
    }
}
