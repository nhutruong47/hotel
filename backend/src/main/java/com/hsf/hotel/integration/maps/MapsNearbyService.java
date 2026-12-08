package com.hsf.hotel.integration.maps;

import com.hsf.hotel.room.model.Room;
import com.hsf.hotel.room.repository.RoomRepository;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.util.*;

/**
 * Goong Maps / Google Maps Places & Directions proxy with curated Da Lat / Tuyen Lam fallback landmarks.
 */
@Service
public class MapsNearbyService {

    private static final Logger log = LoggerFactory.getLogger(MapsNearbyService.class);
    private static final double DEFAULT_LAT = 11.8981;
    private static final double DEFAULT_LNG = 108.4352;

    private final String provider;
    private final String apiKey;
    private final WebClient webClient;
    private final RoomRepository roomRepository;

    public MapsNearbyService(
            @Value("${app.maps.provider:goong}") String provider,
            @Value("${app.maps.api-key:}") String apiKey,
            RoomRepository roomRepository) {
        this.provider = provider;
        this.apiKey = apiKey;
        this.roomRepository = roomRepository;
        String base = "google".equalsIgnoreCase(provider)
                ? "https://maps.googleapis.com"
                : "https://rsapi.goong.io";
        this.webClient = WebClient.builder().baseUrl(base).build();
    }

    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank();
    }

    @CircuitBreaker(name = "mapsApi", fallbackMethod = "nearbyFallback")
    public Map<String, Object> getNearbyLandmarks(Integer roomId) {
        Room room = roomId != null ? roomRepository.findById(roomId).orElse(null) : null;
        double lat = room != null && room.getLatitude() != null ? room.getLatitude() : DEFAULT_LAT;
        double lng = room != null && room.getLongitude() != null ? room.getLongitude() : DEFAULT_LNG;

        List<Map<String, Object>> landmarks = defaultDalatLandmarks(lat, lng);
        String source = "curated_dalat";

        if (isConfigured() && "google".equalsIgnoreCase(provider)) {
            @SuppressWarnings("unchecked")
            Map<String, Object> resp = webClient.get()
                    .uri(b -> b.path("/maps/api/place/nearbysearch/json")
                            .queryParam("location", lat + "," + lng)
                            .queryParam("radius", 5000)
                            .queryParam("type", "tourist_attraction")
                            .queryParam("language", "vi")
                            .queryParam("key", apiKey)
                            .build())
                    .retrieve()
                    .bodyToMono(Map.class)
                    .timeout(Duration.ofSeconds(6))
                    .block();
            if (resp != null && resp.get("results") instanceof List<?> results && !results.isEmpty()) {
                List<Map<String, Object>> live = new ArrayList<>();
                for (int i = 0; i < Math.min(6, results.size()); i++) {
                    if (results.get(i) instanceof Map<?, ?> item) {
                        Map<String, Object> place = new LinkedHashMap<>();
                        place.put("name", String.valueOf(item.get("name")));
                        place.put("vicinity", item.get("vicinity"));
                        place.put("rating", item.get("rating"));
                        live.add(place);
                    }
                }
                landmarks = live;
                source = "google_places";
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("provider", provider);
        out.put("source", source);
        out.put("latitude", lat);
        out.put("longitude", lng);
        out.put("directionsUrl", String.format(Locale.US,
                "https://www.google.com/maps/dir/?api=1&destination=%.6f,%.6f", lat, lng));
        out.put("landmarks", landmarks);
        return out;
    }

    @SuppressWarnings("unused")
    private Map<String, Object> nearbyFallback(Integer roomId, Throwable ex) {
        log.warn("Maps API fallback for room {}: {}", roomId, ex.getMessage());
        return Map.of(
                "provider", provider,
                "source", "curated_dalat",
                "latitude", DEFAULT_LAT,
                "longitude", DEFAULT_LNG,
                "directionsUrl", String.format(Locale.US,
                        "https://www.google.com/maps/dir/?api=1&destination=%.6f,%.6f", DEFAULT_LAT, DEFAULT_LNG),
                "landmarks", defaultDalatLandmarks(DEFAULT_LAT, DEFAULT_LNG)
        );
    }

    private static List<Map<String, Object>> defaultDalatLandmarks(double lat, double lng) {
        return List.of(
                Map.of("name", "Hồ Tuyền Lâm", "category", "Thiên nhiên", "distanceKm", 0.4, "driveMinutes", 2),
                Map.of("name", "Thiền Viện Trúc Lâm", "category", "Văn hóa", "distanceKm", 1.8, "driveMinutes", 5),
                Map.of("name", "Thác Datanla", "category", "Trải nghiệm", "distanceKm", 4.2, "driveMinutes", 10),
                Map.of("name", "Chợ đêm Đà Lạt & Hồ Xuân Hương", "category", "Trung tâm", "distanceKm", 6.5, "driveMinutes", 15),
                Map.of("name", "Sân bay Quốc tế Liên Khương (DLI)", "category", "Sân bay", "distanceKm", 26.0, "driveMinutes", 35)
        );
    }
}
