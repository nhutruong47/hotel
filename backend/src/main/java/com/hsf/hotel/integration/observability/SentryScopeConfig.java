package com.hsf.hotel.integration.observability;

import io.sentry.SentryOptions;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Scrubs sensitive headers and PII before events are dispatched to Sentry.
 */
@Configuration
public class SentryScopeConfig {

    @Bean
    public SentryOptions.BeforeSendCallback sentryBeforeSendCallback() {
        return (event, hint) -> {
            if (event.getRequest() != null && event.getRequest().getHeaders() != null) {
                event.getRequest().getHeaders().remove("Authorization");
                event.getRequest().getHeaders().remove("Cookie");
                event.getRequest().getHeaders().remove("X-XSRF-TOKEN");
            }
            return event;
        };
    }
}
