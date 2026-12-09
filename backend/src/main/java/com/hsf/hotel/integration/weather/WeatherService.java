package com.hsf.hotel.integration.weather;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * OpenWeatherMap API client for Hồ Tuyền Lâm, Đà Lạt (11.8981, 108.4352) with 1-hour cache.
 */
@Service
public class WeatherService {

    private static final Logger log = LoggerFactory.getLogger(WeatherService.class);
    private static final double DALAT_LAT = 11.8981;
    private static final double DALAT_LON = 108.4352;

    private record CachedWeather(Map<String, Object> data, Instant fetchedAt) {}

    private final String apiKey;
    private final WebClient webClient;
    private final AtomicReference<CachedWeather> cache = new AtomicReference<>();

    public WeatherService(
            @Value("${app.weather.openweather.api-key:}") String apiKey,
            @Value("${app.weather.openweather.base-url:https://api.openweathermap.org}") String baseUrl) {
        this.apiKey = apiKey;
        this.webClient = WebClient.builder().baseUrl(baseUrl).build();
    }

    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank();
    }

    @CircuitBreaker(name = "weatherApi", fallbackMethod = "weatherFallback")
    public Map<String, Object> getDalatWeather() {
        CachedWeather cw = cache.get();
        if (cw != null && Duration.between(cw.fetchedAt(), Instant.now()).toMinutes() < 60) {
            return cw.data();
        }
        if (!isConfigured()) {
            return fallbackWeatherData("seasonal_estimate");
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> resp = webClient.get()
                .uri(b -> b.path("/data/2.5/weather")
                        .queryParam("lat", DALAT_LAT)
                        .queryParam("lon", DALAT_LON)
                        .queryParam("appid", apiKey)
                        .queryParam("units", "metric")
                        .queryParam("lang", "vi")
                        .build())
                .retrieve()
                .bodyToMono(Map.class)
                .timeout(Duration.ofSeconds(6))
                .block();

        if (resp != null && resp.get("main") instanceof Map<?, ?> main) {
            double temp = main.get("temp") instanceof Number n ? n.doubleValue() : 19.0;
            int humidity = main.get("humidity") instanceof Number n ? n.intValue() : 78;
            String desc = "Se lạnh, nhiều mây nhẹ";
            if (resp.get("weather") instanceof List<?> list && !list.isEmpty()
                    && list.get(0) instanceof Map<?, ?> w && w.get("description") != null) {
                desc = String.valueOf(w.get("description"));
            }
            Map<String, Object> result = buildWeatherDto(temp, humidity, desc, "openweathermap");
            cache.set(new CachedWeather(result, Instant.now()));
            return result;
        }
        return fallbackWeatherData("seasonal_estimate");
    }

    public String getWeatherPromptSummary() {
        Map<String, Object> w = getDalatWeather();
        return String.format("Thời tiết hiện tại tại Hồ Tuyền Lâm, Đà Lạt: %s°C, độ ẩm %s%%, %s. Gợi ý hoạt động: %s.",
                w.get("temperatureC"), w.get("humidityPercent"), w.get("condition"), w.get("recommendedActivity"));
    }

    @SuppressWarnings("unused")
    private Map<String, Object> weatherFallback(Throwable ex) {
        log.warn("OpenWeatherMap fallback: {}", ex.getMessage());
        return fallbackWeatherData("seasonal_estimate");
    }

    private static Map<String, Object> fallbackWeatherData(String source) {
        return buildWeatherDto(18.5, 76, "Mát mẻ đặc trưng Đà Lạt, có sương sớm", source);
    }

    private static Map<String, Object> buildWeatherDto(double tempC, int humidity, String condition, String source) {
        String lower = condition.toLowerCase();
        String activity = lower.contains("mưa") || lower.contains("rain")
                ? "Thưởng trà nóng bên lò sưởi, liệu trình Spa thư giãn hoặc dùng bữa tối ấm cúng trong biệt thự"
                : "Tiệc BBQ sân vườn giữa rừng thông, chèo SUP Hồ Tuyền Lâm sáng sớm hoặc ngắm hoàng hôn trên sân hiên";

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("location", "Hồ Tuyền Lâm, Đà Lạt");
        m.put("temperatureC", Math.round(tempC * 10.0) / 10.0);
        m.put("humidityPercent", humidity);
        m.put("condition", condition);
        m.put("recommendedActivity", activity);
        m.put("source", source);
        return m;
    }
}
