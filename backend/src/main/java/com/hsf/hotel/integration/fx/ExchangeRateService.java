package com.hsf.hotel.integration.fx;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Live FX exchange rates (VND base) for international guests viewing prices in USD/EUR/KRW/AUD/JPY.
 * Accounting stays strictly in VND per ADR-0009 Q6.
 */
@Service
public class ExchangeRateService {

    private static final Logger log = LoggerFactory.getLogger(ExchangeRateService.class);

    public record FxSnapshot(String base, Map<String, Double> rates, String source, Instant updatedAt) {}

    private final String apiUrl;
    private final String apiKey;
    private final WebClient webClient;
    private final AtomicReference<FxSnapshot> cached = new AtomicReference<>(defaultSnapshot());

    public ExchangeRateService(
            @Value("${app.fx.api-url:https://open.er-api.com/v6/latest/VND}") String apiUrl,
            @Value("${app.fx.api-key:}") String apiKey) {
        this.apiUrl = apiUrl;
        this.apiKey = apiKey;
        this.webClient = WebClient.builder().build();
    }

    public boolean isConfigured() {
        return apiUrl != null && !apiUrl.isBlank();
    }

    public FxSnapshot getCurrentRates() {
        return cached.get();
    }

    @Scheduled(fixedDelayString = "${app.fx.refresh-ms:21600000}", initialDelayString = "60000")
    @CircuitBreaker(name = "fxRates", fallbackMethod = "refreshFallback")
    public void refreshRates() {
        if (!isConfigured()) return;
        String url = (apiKey != null && !apiKey.isBlank() && apiUrl.contains("{apiKey}"))
                ? apiUrl.replace("{apiKey}", apiKey)
                : apiUrl;

        @SuppressWarnings("unchecked")
        Map<String, Object> resp = webClient.get()
                .uri(url)
                .retrieve()
                .bodyToMono(Map.class)
                .timeout(Duration.ofSeconds(8))
                .block();

        if (resp != null && resp.get("rates") instanceof Map<?, ?> rawRates) {
            Map<String, Double> picked = new LinkedHashMap<>();
            picked.put("VND", 1.0);
            for (String code : new String[]{"USD", "EUR", "GBP", "AUD", "KRW", "JPY", "SGD"}) {
                Object val = rawRates.get(code);
                if (val instanceof Number n) {
                    picked.put(code, n.doubleValue());
                }
            }
            if (picked.size() > 1) {
                cached.set(new FxSnapshot("VND", picked, "live_fx_api", Instant.now()));
                log.info("Refreshed live FX rates ({} currencies)", picked.size());
            }
        }
    }

    @SuppressWarnings("unused")
    private void refreshFallback(Throwable ex) {
        log.warn("FX rate refresh failed; keeping cached rates: {}", ex.getMessage());
    }

    private static FxSnapshot defaultSnapshot() {
        Map<String, Double> fallback = new LinkedHashMap<>();
        fallback.put("VND", 1.0);
        fallback.put("USD", 0.0000393);
        fallback.put("EUR", 0.0000365);
        fallback.put("GBP", 0.0000312);
        fallback.put("AUD", 0.0000605);
        fallback.put("KRW", 0.0545);
        fallback.put("JPY", 0.00605);
        fallback.put("SGD", 0.0000528);
        return new FxSnapshot("VND", fallback, "fallback_reference", Instant.now());
    }
}
