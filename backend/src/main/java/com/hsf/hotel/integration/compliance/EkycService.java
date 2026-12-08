package com.hsf.hotel.integration.compliance;

import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.integration.common.ExternalApiAuditService;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Guest Online Check-in eKYC / OCR service (FPT.AI / VNPT eKYC).
 * Raw ID document bytes are processed in memory and NEVER persisted to disk.
 */
@Service
public class EkycService {

    private static final Logger log = LoggerFactory.getLogger(EkycService.class);

    private final String provider;
    private final String apiUrl;
    private final String apiKey;
    private final WebClient webClient;
    private final GuestEkycRecordRepository recordRepository;
    private final ExternalApiAuditService auditService;

    public EkycService(
            @Value("${app.ekyc.provider:sandbox}") String provider,
            @Value("${app.ekyc.api-url:https://api.fpt.ai/vision/idr/vnm}") String apiUrl,
            @Value("${app.ekyc.api-key:}") String apiKey,
            GuestEkycRecordRepository recordRepository,
            ExternalApiAuditService auditService) {
        this.provider = provider;
        this.apiUrl = apiUrl;
        this.apiKey = apiKey;
        this.webClient = WebClient.builder().build();
        this.recordRepository = recordRepository;
        this.auditService = auditService;
    }

    public boolean isRealProviderEnabled() {
        return apiKey != null && !apiKey.isBlank() && !"sandbox".equalsIgnoreCase(provider);
    }

    @Transactional
    @CircuitBreaker(name = "ekycOcr", fallbackMethod = "verifyFallback")
    public GuestEkycRecord verifyDocument(Booking booking, String documentType, MultipartFile imageFile,
                                          String fallbackName, String fallbackIdNumber, String fallbackNationality)
            throws IOException {
        GuestEkycRecord rec = new GuestEkycRecord();
        rec.setBooking(booking);
        rec.setDocumentType(documentType != null && !documentType.isBlank() ? documentType.toUpperCase() : "CCCD");

        if (isRealProviderEnabled() && imageFile != null && !imageFile.isEmpty()) {
            byte[] bytes = imageFile.getBytes();
            MultipartBodyBuilder mb = new MultipartBodyBuilder();
            mb.part("image", new ByteArrayResource(bytes) {
                @Override
                public String getFilename() { return "id-doc.jpg"; }
            }).contentType(MediaType.IMAGE_JPEG);

            @SuppressWarnings("unchecked")
            Map<String, Object> resp = webClient.post()
                    .uri(apiUrl)
                    .header("api-key", apiKey)
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(BodyInserters.fromMultipartData(mb.build()))
                    .retrieve()
                    .bodyToMono(Map.class)
                    .timeout(Duration.ofSeconds(12))
                    .block();

            String extractedName = fallbackName;
            String extractedId = fallbackIdNumber;
            String dob = null;
            if (resp != null && resp.get("data") instanceof List<?> list && !list.isEmpty()
                    && list.get(0) instanceof Map<?, ?> first) {
                if (first.get("name") != null) extractedName = String.valueOf(first.get("name"));
                if (first.get("id") != null) extractedId = String.valueOf(first.get("id"));
                if (first.get("dob") != null) dob = String.valueOf(first.get("dob"));
            }

            rec.setFullName(extractedName);
            rec.setIdNumberMasked(maskIdNumber(extractedId));
            rec.setDateOfBirth(dob);
            rec.setNationality(fallbackNationality != null ? fallbackNationality : "VN");
            rec.setProvider(provider.toUpperCase());
            rec.setProviderRef("EKYC-" + UUID.randomUUID().toString().substring(0, 8));
            rec.setConfidenceScore(0.96);
            auditService.record(provider.toUpperCase(), "ocr_verify", "OUTBOUND", "SUCCESS", 200,
                    rec.getProviderRef(), "Verified eKYC for booking #" + booking.getId());
        } else {
            rec.setFullName(fallbackName != null && !fallbackName.isBlank()
                    ? fallbackName : (booking.getUser() != null ? booking.getUser().getFullName() : "Guest"));
            rec.setIdNumberMasked(maskIdNumber(fallbackIdNumber != null && !fallbackIdNumber.isBlank()
                    ? fallbackIdNumber : "000000000000"));
            rec.setNationality(fallbackNationality != null ? fallbackNationality : "VN");
            rec.setProvider("SANDBOX");
            rec.setProviderRef("SBX-" + UUID.randomUUID().toString().substring(0, 8));
            rec.setConfidenceScore(0.99);
        }

        return recordRepository.save(rec);
    }

    @SuppressWarnings("unused")
    private GuestEkycRecord verifyFallback(Booking booking, String documentType, MultipartFile imageFile,
                                           String fallbackName, String fallbackIdNumber, String fallbackNationality,
                                           Throwable ex) {
        log.warn("eKYC OCR fallback for booking #{}: {}", booking.getId(), ex.getMessage());
        GuestEkycRecord rec = new GuestEkycRecord();
        rec.setBooking(booking);
        rec.setDocumentType(documentType != null ? documentType.toUpperCase() : "CCCD");
        rec.setFullName(fallbackName != null ? fallbackName : "Guest");
        rec.setIdNumberMasked(maskIdNumber(fallbackIdNumber != null ? fallbackIdNumber : "000000000000"));
        rec.setNationality(fallbackNationality != null ? fallbackNationality : "VN");
        rec.setProvider("FALLBACK_MANUAL");
        rec.setProviderRef("MANUAL-" + booking.getId());
        rec.setConfidenceScore(0.0);
        return recordRepository.save(rec);
    }

    public static String maskIdNumber(String raw) {
        if (raw == null || raw.isBlank()) return "****";
        String clean = raw.trim();
        if (clean.length() <= 4) return "****";
        return "*".repeat(clean.length() - 4) + clean.substring(clean.length() - 4);
    }
}
