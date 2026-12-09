package com.hsf.hotel.integration.analytics;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Server-side Product Analytics (PostHog Capture API) so revenue events are never lost to ad-blockers.
 */
@Service
public class PostHogAnalyticsService {

    private static final Logger log = LoggerFactory.getLogger(PostHogAnalyticsService.class);

    private final boolean enabled;
    private final String apiKey;
    private final WebClient webClient;

    public PostHogAnalyticsService(
            @Value("${app.analytics.posthog.api-key:}") String apiKey,
            @Value("${app.analytics.posthog.host:https://us.i.posthog.com}") String host) {
        this.apiKey = apiKey;
        this.enabled = apiKey != null && !apiKey.isBlank();
        this.webClient = WebClient.builder().baseUrl(host).build();
    }

    public boolean isEnabled() {
        return enabled;
    }

    @Async
    public void capture(String distinctId, String eventName, Map<String, Object> properties) {
        if (!enabled) return;
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("api_key", apiKey);
            body.put("event", eventName);
            body.put("distinct_id", distinctId != null ? distinctId : "anonymous");
            body.put("properties", properties != null ? properties : Map.of());

            webClient.post()
                    .uri("/capture/")
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(body)
                    .retrieve()
                    .toBodilessEntity()
                    .timeout(Duration.ofSeconds(5))
                    .block();
        } catch (Exception e) {
            log.debug("PostHog capture failed for event {}: {}", eventName, e.getMessage());
        }
    }
}
