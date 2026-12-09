package com.hsf.hotel.common.service;

import com.hsf.hotel.integration.weather.WeatherService;
import com.hsf.hotel.room.model.Room;
import com.hsf.hotel.room.repository.RoomRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class GeminiService {

    private static final Logger log = LoggerFactory.getLogger(GeminiService.class);
    private static final int MAX_RETRIES = 3;
    private static final long RATE_LIMIT_BASE_WAIT_MS = 20_000L;
    private static final long GENERIC_RETRY_WAIT_MS = 5_000L;

    private final String apiKey;
    private final String model;
    private final WebClient webClient;
    private final RoomRepository roomRepository;
    private WeatherService weatherService;

    @Autowired(required = false)
    public void setWeatherService(WeatherService weatherService) {
        this.weatherService = weatherService;
    }

    /** ADR-0009 Q6: quoted to guests in VND, same value the booking engine charges. */
    @Value("${app.pricing.extra-guest-fee-per-night:625000}")
    private java.math.BigDecimal extraGuestFeePerNight = new java.math.BigDecimal("625000");

    public GeminiService(@Value("${gemini.api.key:}") String apiKey,
                         @Value("${gemini.api.model:gemini-2.0-flash}") String model,
                         RoomRepository roomRepository) {
        this.apiKey = apiKey;
        this.model = model;
        this.roomRepository = roomRepository;
        this.webClient = WebClient.builder()
                .baseUrl("https://generativelanguage.googleapis.com")
                .codecs(c -> c.defaultCodecs().maxInMemorySize(10 * 1024 * 1024))
                .build();
    }

    @Transactional(readOnly = true)
    public String getAiRecommendation(String userRequest) {
        log.info("AI request received (length={})", userRequest == null ? 0 : userRequest.length());

        List<Room> availableRooms = roomRepository.findByIsAvailableTrue();
        log.info("Found {} available rooms", availableRooms.size());
        if (availableRooms.isEmpty()) {
            return "Hiện tại không có phòng trống. Vui lòng quay lại sau!";
        }

        String roomsContext = availableRooms.stream()
                .map(room -> String.format(
                        "- Biệt thự %s (Mã %s, Loại %s): Sức chứa tối đa %d khách, %d phòng ngủ. Giá gốc: %s VND/đêm. Slug: /villas/%s. Tiện ích: %s. Mô tả: %s",
                        room.getRoomTypeDisplayName() != null ? room.getRoomTypeDisplayName() : "Villa",
                        room.getRoomNumber(),
                        room.getRoomType() != null ? room.getRoomType().getName() : "",
                        room.getCapacity() != null ? room.getCapacity() : 2,
                        room.getBedrooms() != null ? room.getBedrooms() : 1,
                        room.getPricePerNight().toString(),
                        room.getSlug() != null ? room.getSlug() : room.getId().toString(),
                        room.getAmenities() != null ? room.getAmenities().stream().map(com.hsf.hotel.room.model.Amenity::getName).collect(Collectors.joining(", ")) : "Đầy đủ",
                        room.getDescription() != null ? room.getDescription() : ""))
                .collect(Collectors.joining("\n"));

        String weatherContext = weatherService != null
                ? weatherService.getWeatherPromptSummary()
                : "Thời tiết Đà Lạt mát mẻ quanh năm (15-22°C).";

        String prompt = String.format("""
                Bạn là Nhu AI Concierge — Chuyên viên tư vấn lưu trú cao cấp tại Nhu Villas (Khu nghỉ dưỡng biệt thự riêng tư tại Hồ Tuyền Lâm, Đà Lạt).
                
                THỜI TIẾT & TRẢI NGHIỆM TẠI RESORT:
                %s

                THÔNG TIN VILLA HIỆN CÓ:
                %s

                CHÍNH SÁCH LƯU TRÚ & DỊCH VỤ:
                - Check-in: 14:00 | Check-out: 12:00
                - Giá đã bao gồm bữa sáng buffet/a la carte và dịch vụ dọn phòng hàng ngày.
                - Phụ thu cuối tuần (Thứ 6, Thứ 7) +15%%. Phụ thu thêm khách (từ khách thứ 3): %s VND/người/đêm. Giá chưa gồm phí dịch vụ 8%% và VAT 10%%.
                - Hủy phòng trước 3 ngày được hoàn tiền 100%%, từ 1-3 ngày hoàn 50%%, dưới 24h không hoàn tiền.

                YÊU CẦU CỦA KHÁCH HÀNG:
                %s

                HƯỚNG DẪN TRẢ LỜI:
                1. Tư vấn lịch thiệp, sang trọng, ấm áp bằng tiếng Việt.
                2. Gợi ý 1-2 căn biệt thự phù hợp nhất với nhu cầu, nêu rõ ưu điểm, sức chứa và giá cả.
                3. Đính kèm đường dẫn xem chi tiết (ví dụ: /villas/garden-pool-villa-da-lat) và gợi ý 1 trải nghiệm phù hợp thời tiết.
                4. Tuyệt đối không bịa đặt biệt thự hoặc giá cả không có trong danh sách trên.
                """, weatherContext, roomsContext,
                String.format(java.util.Locale.US, "%,.0f", extraGuestFeePerNight),
                userRequest);

        if (apiKey == null || apiKey.isBlank() || apiKey.startsWith("your-")) {
            return genericFallback(availableRooms, userRequest);
        }

        for (int attempt = 1; attempt <= MAX_RETRIES; attempt++) {
            try {
                String response = callGeminiApi(prompt);
                if (response != null) {
                    return response;
                }
                log.warn("No response from Gemini on attempt {}", attempt);
                return genericFallback(availableRooms, userRequest);
            } catch (WebClientResponseException e) {
                String body = e.getResponseBodyAsString();
                log.warn("Gemini API error attempt {}: {} - {}", attempt, e.getStatusCode(), body);
                if (e.getStatusCode().value() == 429 || body.contains("RESOURCE_EXHAUSTED")) {
                    if (attempt < MAX_RETRIES) {
                        sleep(RATE_LIMIT_BASE_WAIT_MS * attempt);
                        continue;
                    }
                    return rateLimitFallback(availableRooms, userRequest);
                }
                return genericFallback(availableRooms, userRequest);
            } catch (Exception e) {
                log.warn("Error on attempt {}: {} - {}", attempt, e.getClass().getSimpleName(), e.getMessage());
                if (attempt >= MAX_RETRIES) {
                    return genericFallback(availableRooms, userRequest);
                }
                sleep(GENERIC_RETRY_WAIT_MS);
            }
        }
        return genericFallback(availableRooms, userRequest);
    }

    private String callGeminiApi(String prompt) {
        Map<String, Object> requestBody = Map.of(
                "contents", List.of(Map.of("parts", List.of(Map.of("text", prompt)))),
                "generationConfig", Map.of("temperature", 0.7, "maxOutputTokens", 1024)
        );
        String uri = String.format("/v1beta/models/%s:generateContent?key=%s", model, apiKey);

        @SuppressWarnings("unchecked")
        Map<String, Object> result = webClient.post()
                .uri(uri)
                .header("Content-Type", "application/json")
                .bodyValue(requestBody)
                .retrieve()
                .bodyToMono(Map.class)
                .timeout(Duration.ofSeconds(60))
                .block();

        if (result != null && result.containsKey("candidates")) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> candidates = (List<Map<String, Object>>) result.get("candidates");
            if (!candidates.isEmpty()) {
                @SuppressWarnings("unchecked")
                Map<String, Object> content = (Map<String, Object>) candidates.get(0).get("content");
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> parts = (List<Map<String, Object>>) content.get("parts");
                if (!parts.isEmpty()) {
                    String response = (String) parts.get(0).get("text");
                    log.info("Gemini response received (length={})",
                            response == null ? 0 : response.length());
                    return response;
                }
            }
        }
        return null;
    }

    private String rateLimitFallback(List<Room> rooms, String request) {
        return "AI đang bận do giới hạn số lượng yêu cầu. Vui lòng đợi 1 phút rồi thử lại!\n\n"
                + "Dưới đây là gợi ý phòng tự động:\n\n"
                + renderFallback(rooms, request);
    }

    private String genericFallback(List<Room> rooms, String request) {
        return "Xin chào quý khách! Em là Nhu AI Concierge tại Nhu Villas Đà Lạt.\n\n"
                + renderFallback(rooms, request);
    }

    private String renderFallback(List<Room> rooms, String userRequest) {
        String r = userRequest == null ? "" : userRequest.toLowerCase();
        List<Room> suggestions;
        if (r.contains("vip") || r.contains("sang trọng") || r.contains("cao cấp") || r.contains("signature") || r.contains("estate")) {
            suggestions = rooms.stream()
                    .filter(x -> x.getRoomType().getName().toUpperCase().contains("SIGNATURE")
                            || x.getRoomType().getName().toUpperCase().contains("RESIDENCE"))
                    .limit(2).toList();
        } else if (r.contains("gia đình") || r.contains("4 người") || r.contains("6 người") || r.contains("nhóm") || r.contains("family")) {
            suggestions = rooms.stream()
                    .filter(x -> x.getCapacity() != null && x.getCapacity() >= 4)
                    .limit(2).toList();
        } else if (r.contains("cặp đôi") || r.contains("lãng mạn") || r.contains("2 người") || r.contains("honeymoon") || r.contains("trăng mật")) {
            suggestions = rooms.stream()
                    .filter(x -> x.getCapacity() != null && x.getCapacity() == 2)
                    .limit(2).toList();
        } else if (r.contains("rẻ") || r.contains("tiết kiệm") || r.contains("hợp lý") || r.contains("giá")) {
            suggestions = rooms.stream()
                    .sorted((a, b) -> a.getPricePerNight().compareTo(b.getPricePerNight()))
                    .limit(2).toList();
        } else {
            suggestions = rooms.stream().limit(3).toList();
        }
        if (suggestions.isEmpty()) {
            suggestions = rooms.stream().limit(2).toList();
        }

        StringBuilder sb = new StringBuilder("Dựa trên nhu cầu của quý khách, Nhu Villas xin gợi ý các biệt thự phù hợp nhất:\n\n");
        for (Room room : suggestions) {
            sb.append(String.format("• %s (%s) — Tối đa %d khách, %d phòng ngủ%n",
                    room.getRoomTypeDisplayName(), room.getRoomNumber(),
                    room.getCapacity() != null ? room.getCapacity() : 2,
                    room.getBedrooms() != null ? room.getBedrooms() : 1));
            sb.append(String.format("  Giá tham khảo: %s VND/đêm | Xem chi tiết: /villas/%s%n",
                    room.getPricePerNight(),
                    room.getSlug() != null ? room.getSlug() : room.getId()));
            if (room.getDescription() != null && !room.getDescription().isEmpty()) {
                sb.append(String.format("  Điểm nhấn: %s%n", room.getDescription()));
            }
            sb.append("\n");
        }
        sb.append("🎁 Ưu đãi hiện hành: Nhập mã WELCOME10 (giảm 10%) hoặc HONEYMOON20 (giảm 20% từ 2 đêm) tại bước đặt phòng!");
        return sb.toString();
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }
}
