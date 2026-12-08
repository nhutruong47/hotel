package com.hsf.hotel.integration.captcha;

import com.hsf.hotel.config.ErrorCodes;
import com.hsf.hotel.exception.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Aspect
@Component
public class CaptchaAspect {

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
        String token = request.getHeader("X-Captcha-Token");
        String ip = request.getRemoteAddr();
        if (!turnstileService.verify(token, ip, requireCaptcha.action())) {
            throw new ApiException(HttpStatus.FORBIDDEN, ErrorCodes.FORBIDDEN,
                    "Xác thực chống bot không hợp lệ. Vui lòng thử lại.");
        }
    }
}
