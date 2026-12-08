package com.hsf.hotel.integration.captcha;

import com.hsf.hotel.config.ErrorCodes;
import com.hsf.hotel.exception.ApiException;
import com.hsf.hotel.security.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Enforces {@link RequireCaptcha}: the request must carry a Turnstile token in the
 * {@value #TOKEN_HEADER} header, minted for the endpoint's action (ADR-0013).
 */
@Aspect
@Component
public class CaptchaAspect {

    public static final String TOKEN_HEADER = "X-Captcha-Token";

    private final TurnstileService turnstileService;

    public CaptchaAspect(TurnstileService turnstileService) {
        this.turnstileService = turnstileService;
    }

    @Before("@annotation(requireCaptcha)")
    public void verifyCaptcha(RequireCaptcha requireCaptcha) {
        if (!turnstileService.isEnabled()) {
            return;
        }
        ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs == null) {
            return;
        }
        HttpServletRequest request = attrs.getRequest();
        String token = request.getHeader(TOKEN_HEADER);
        // Behind nginx getRemoteAddr() is the proxy; Cloudflare wants the visitor's IP.
        String ip = ClientIpResolver.resolve(request);
        if (!turnstileService.verify(token, ip, requireCaptcha.action())) {
            throw new ApiException(HttpStatus.FORBIDDEN, ErrorCodes.CAPTCHA_INVALID,
                    "Xác thực chống bot không hợp lệ. Vui lòng thử lại.");
        }
    }
}
