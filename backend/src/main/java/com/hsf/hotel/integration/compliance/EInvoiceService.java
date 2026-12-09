package com.hsf.hotel.integration.compliance;

import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.integration.common.ExternalApiAuditService;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.reactive.function.client.WebClient;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * Vietnam VAT e-Invoice service (MISA meInvoice / VNPT Invoice adapter + sandbox fallback).
 */
@Service
public class EInvoiceService {

    private static final Logger log = LoggerFactory.getLogger(EInvoiceService.class);

    private final String provider;
    private final String apiUrl;
    private final String apiToken;
    private final WebClient webClient;
    private final BookingEInvoiceRepository invoiceRepository;
    private final ExternalApiAuditService auditService;

    public EInvoiceService(
            @Value("${app.einvoice.provider:sandbox}") String provider,
            @Value("${app.einvoice.api-url:}") String apiUrl,
            @Value("${app.einvoice.api-token:}") String apiToken,
            BookingEInvoiceRepository invoiceRepository,
            ExternalApiAuditService auditService) {
        this.provider = provider;
        this.apiUrl = apiUrl;
        this.apiToken = apiToken;
        this.webClient = WebClient.builder().build();
        this.invoiceRepository = invoiceRepository;
        this.auditService = auditService;
    }

    public boolean isRealProviderEnabled() {
        return apiUrl != null && !apiUrl.isBlank() && apiToken != null && !apiToken.isBlank()
                && !"sandbox".equalsIgnoreCase(provider);
    }

    @Transactional
    @CircuitBreaker(name = "einvoice", fallbackMethod = "issueFallback")
    public BookingEInvoice issueInvoice(Booking booking, String taxCode, String companyName,
                                        String companyAddress, String buyerEmail) {
        var existing = invoiceRepository.findByBookingId(booking.getId());
        if (existing.isPresent() && "ISSUED".equals(existing.get().getStatus())) {
            return existing.get();
        }

        BigDecimal total = booking.getTotalPrice() != null ? booking.getTotalPrice() : BigDecimal.ZERO;
        BigDecimal vat = total.multiply(new BigDecimal("10"))
                .divide(new BigDecimal("110"), 0, RoundingMode.HALF_UP);

        BookingEInvoice inv = existing.orElseGet(BookingEInvoice::new);
        inv.setBooking(booking);
        inv.setTaxCode(taxCode);
        inv.setCompanyName(companyName);
        inv.setCompanyAddress(companyAddress);
        inv.setBuyerEmail(buyerEmail != null && !buyerEmail.isBlank() ? buyerEmail : booking.getGuestEmail());
        inv.setTotalAmount(total);
        inv.setVatAmount(vat);

        if (isRealProviderEnabled()) {
            @SuppressWarnings("unchecked")
            Map<String, Object> resp = webClient.post()
                    .uri(apiUrl)
                    .header("Authorization", "Bearer " + apiToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(Map.of(
                            "bookingRef", "NV-" + booking.getId(),
                            "taxCode", taxCode != null ? taxCode : "",
                            "companyName", companyName != null ? companyName : "",
                            "buyerEmail", inv.getBuyerEmail() != null ? inv.getBuyerEmail() : "",
                            "totalAmount", total,
                            "vatAmount", vat
                    ))
                    .retrieve()
                    .bodyToMono(Map.class)
                    .timeout(Duration.ofSeconds(12))
                    .block();

            inv.setProvider(provider.toUpperCase());
            inv.setInvoiceNumber(resp != null && resp.get("invoiceNumber") != null
                    ? String.valueOf(resp.get("invoiceNumber")) : "INV-" + booking.getId());
            inv.setLookupCode(resp != null && resp.get("lookupCode") != null
                    ? String.valueOf(resp.get("lookupCode")) : UUID.randomUUID().toString().substring(0, 12).toUpperCase());
            inv.setPdfUrl(resp != null && resp.get("pdfUrl") != null ? String.valueOf(resp.get("pdfUrl")) : null);
            inv.setStatus("ISSUED");
            inv.setIssuedAt(LocalDateTime.now());
            auditService.record(provider.toUpperCase(), "issue_einvoice", "OUTBOUND", "SUCCESS", 200,
                    inv.getInvoiceNumber(), "Issued VAT e-Invoice for booking #" + booking.getId());
        } else {
            inv.setProvider("SANDBOX");
            inv.setInvoiceNumber("NV-VAT-" + String.format("%06d", booking.getId()));
            inv.setLookupCode("LKP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
            inv.setStatus("ISSUED");
            inv.setIssuedAt(LocalDateTime.now());
        }
        return invoiceRepository.save(inv);
    }

    @SuppressWarnings("unused")
    private BookingEInvoice issueFallback(Booking booking, String taxCode, String companyName,
                                          String companyAddress, String buyerEmail, Throwable ex) {
        log.error("e-Invoice issuance failed for booking #{}: {}", booking.getId(), ex.getMessage());
        auditService.record(provider.toUpperCase(), "issue_einvoice", "OUTBOUND", "FAILED", null,
                "NV-" + booking.getId(), ex.getMessage());
        BookingEInvoice inv = invoiceRepository.findByBookingId(booking.getId()).orElseGet(BookingEInvoice::new);
        inv.setBooking(booking);
        inv.setProvider(provider.toUpperCase());
        inv.setTaxCode(taxCode);
        inv.setCompanyName(companyName);
        inv.setTotalAmount(booking.getTotalPrice() != null ? booking.getTotalPrice() : BigDecimal.ZERO);
        inv.setStatus("FAILED");
        return invoiceRepository.save(inv);
    }
}
