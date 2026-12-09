package com.hsf.hotel.integration.captcha;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a controller endpoint as protected by Cloudflare Turnstile anti-bot verification
 * when {@code app.captcha.turnstile.enabled=true}.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireCaptcha {
    String action() default "general";
}
