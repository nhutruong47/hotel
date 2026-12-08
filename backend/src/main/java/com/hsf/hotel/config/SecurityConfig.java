package com.hsf.hotel.config;
import com.hsf.hotel.user.model.User;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = true, securedEnabled = true, jsr250Enabled = true)
public class SecurityConfig {

    @Value("${app.cors.allowed-origins:http://localhost:5173,http://localhost:4173,http://localhost:8080}")
    private String allowedOrigins;

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration cfg = new CorsConfiguration();
        List<String> origins = Stream.of(allowedOrigins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
        cfg.setAllowedOrigins(origins);
        cfg.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        // Explicit, narrow allowlist of headers instead of wildcard. CSRF
        // header is required for state-changing requests.
        cfg.setAllowedHeaders(List.of(
                "Authorization", "Content-Type", "Accept", "Origin",
                "X-Request-Id", "X-XSRF-TOKEN", "Idempotency-Key", "X-Captcha-Token"));
        cfg.setExposedHeaders(List.of("Set-Cookie", "X-Request-Id"));
        cfg.setAllowCredentials(true);
        cfg.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cfg);
        return source;
    }

    /**
     * Session authentication strategy that rotates the JSESSIONID after a
     * successful login (mitigates session-fixation) and ensures the session
     * is created only when required.
     */
    @Bean
    public SessionAuthenticationStrategy sessionAuthenticationStrategy() {
        // ChangeSessionIdAuthenticationStrategy rotates the JSESSIONID after a
        // successful login, mitigating session-fixation. It also copies
        // attributes from the old session by default, which is the desired
        // behaviour for the session-bridge auth model.
        return new org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy();
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http,
                                           SessionAuthBridgeFilter sessionAuthBridgeFilter,
                                           SessionAuthenticationStrategy sessionAuthenticationStrategy,
                                           ApiSecurityErrorWriter securityErrorWriter) throws Exception {
        http
                .addFilterBefore(sessionAuthBridgeFilter, org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter.class)
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .csrf(csrf -> csrf.disable()) // CSRF is enforced by CsrfCookieFilter
                .headers(headers -> headers
                        .httpStrictTransportSecurity(hsts -> hsts.includeSubDomains(true).maxAgeInSeconds(31536000))
                        .contentSecurityPolicy(csp -> csp.policyDirectives(
                                "default-src 'self'; " +
                                "script-src 'self' https://js.stripe.com https://challenges.cloudflare.com https://accounts.google.com https://appleid.cdn-apple.com https://maps.googleapis.com https://us-assets.i.posthog.com; " +
                                "style-src 'self' 'unsafe-inline' https://fonts.googleapis.com https://accounts.google.com; " +
                                "img-src 'self' data: blob: https:; " +
                                "font-src 'self' data: https://fonts.gstatic.com; " +
                                "connect-src 'self' https://api.stripe.com https://m.stripe.network https://m.stripe.com https://generativelanguage.googleapis.com https://challenges.cloudflare.com https://accounts.google.com https://us.i.posthog.com https://*.ingest.sentry.io https://maps.googleapis.com https://rsapi.goong.io; " +
                                "frame-src https://js.stripe.com https://hooks.stripe.com https://m.stripe.network https://m.stripe.com https://challenges.cloudflare.com https://accounts.google.com; " +
                                "object-src 'none'; base-uri 'self'; frame-ancestors 'none'"))
                        .frameOptions(frame -> frame.deny())
                        .referrerPolicy(referrer -> referrer.policy(
                                org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                        .permissionsPolicyHeader(p -> p.policy(
                                "camera=(), microphone=(), geolocation=(), payment=(), usb=()"))
                )
                .authorizeHttpRequests(authorize -> authorize
                        // Actuator probes (used by orchestrators) must be reachable unauthenticated.
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        // Public static resources (images, CSS, JS, uploaded files)
                        .requestMatchers("/images/**", "/assets/**", "/static/**", "/uploads/**", "/*.html", "/*.js", "/*.css", "/*.ico", "/*.png", "/*.jpg", "/*.webp", "/*.woff*").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/rooms", "/api/v1/rooms/**", "/api/v1/reviews/room/**", "/api/v1/blogs", "/api/v1/blogs/**", "/api/v1/health", "/api/v1/vouchers/validate", "/api/v1/vouchers/preview", "/api/v1/bookings/pricing-preview", "/api/v1/bookings/vouchers/validate", "/api/v1/promotions/**", "/api/v1/faqs/**", "/api/v1/currency/rates", "/api/v1/weather/**", "/api/v1/maps/**", "/api/v1/captcha/config", "/api/v1/ota/rooms/*/calendar.ics", "/api/v1/payments/webhook/vnpay").permitAll()
                        // Public Auth endpoints
                        .requestMatchers("/api/v1/auth/login", "/api/v1/auth/register", "/api/v1/auth/forgot-password", "/api/v1/auth/reset-password", "/api/v1/auth/verify", "/api/v1/auth/resend-verification", "/api/v1/auth/session", "/api/v1/auth/logout", "/api/v1/auth/oauth/**").permitAll()
                        // Public voucher preview/validate as POST too (used by booking page)
                        .requestMatchers(HttpMethod.POST, "/api/v1/vouchers/validate", "/api/v1/vouchers/preview", "/api/v1/bookings/vouchers/validate").permitAll()
                        // Public contact form and AI concierge recommendation
                        .requestMatchers(HttpMethod.POST, "/api/v1/contact", "/api/v1/ai/recommend").permitAll()
                        // Only provider-specific, internally authenticated webhook routes are public.
                        .requestMatchers(HttpMethod.POST,
                                "/api/v1/payments/webhook/stripe",
                                "/api/v1/payments/webhook/sepay",
                                "/api/v1/payments/webhook/momo",
                                "/api/v1/webhooks/email/resend").permitAll()
                        // Admin endpoints require ADMIN role (defense-in-depth even if service-layer checks are forgotten)
                        .requestMatchers("/api/v1/admin/**").hasAnyRole("STAFF", "MANAGER", "ADMIN")
                        // User self-service endpoints must NOT require ADMIN. They
                        // are reachable by any authenticated user but ownership is
                        // re-checked in the service layer.
                        .requestMatchers(HttpMethod.GET, "/api/v1/users").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/users/me").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/v1/users/*").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/users/*").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/users/*").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/users/*").hasRole("ADMIN")
                        // All other API endpoints require an authenticated user
                        .requestMatchers("/api/v1/**").authenticated()
                        // SPA fallback for non-API paths
                        .requestMatchers("/**").permitAll()
                )
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable())
                .logout(logout -> logout.disable())
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                        .sessionAuthenticationStrategy(sessionAuthenticationStrategy))
                .exceptionHandling(ex -> ex.authenticationEntryPoint((request, response, authException) -> {
                    String uri = request.getRequestURI();
                    if (uri != null && uri.startsWith("/api/")) {
                        securityErrorWriter.write(response, HttpStatus.UNAUTHORIZED,
                                ErrorCodes.UNAUTHORIZED, "Authentication required");
                    } else {
                        response.setStatus(HttpStatus.UNAUTHORIZED.value());
                        response.sendRedirect("/login");
                    }
                }).accessDeniedHandler((request, response, accessDeniedException) ->
                        securityErrorWriter.write(response, HttpStatus.FORBIDDEN,
                                ErrorCodes.FORBIDDEN, "You do not have permission to perform this action")));

        return http.build();
    }
}
