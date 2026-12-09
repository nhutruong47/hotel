package com.hsf.hotel.integration.payment;

import com.hsf.hotel.booking.model.Booking;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Dynamic VietQR generator paired with {@code SepayWebhookApi}.
 * Pre-fills exact amount and {@code NV-{bookingId}} transfer memo to eliminate manual typos.
 */
@Service
public class VietQrService {

    private final String bankId;
    private final String accountNo;
    private final String accountName;
    private final String template;

    public VietQrService(
            @Value("${app.payment.vietqr.bank-id:MB}") String bankId,
            @Value("${app.payment.vietqr.account-no:}") String accountNo,
            @Value("${app.payment.vietqr.account-name:NHU VILLAS RESORT}") String accountName,
            @Value("${app.payment.vietqr.template:compact2}") String template) {
        this.bankId = bankId;
        this.accountNo = accountNo;
        this.accountName = accountName;
        this.template = template;
    }

    public boolean isConfigured() {
        return bankId != null && !bankId.isBlank() && accountNo != null && !accountNo.isBlank();
    }

    public Map<String, Object> generateQrForBooking(Booking booking) {
        BigDecimal amount = booking.getTotalPrice() != null ? booking.getTotalPrice() : BigDecimal.ZERO;
        long amountVnd = amount.longValue();
        String transferContent = "NV-" + booking.getId();
        String acct = isConfigured() ? accountNo : "0000000000";

        String qrUrl = String.format(
                "https://img.vietqr.io/image/%s-%s-%s.png?amount=%d&addInfo=%s&accountName=%s",
                urlEnc(bankId),
                urlEnc(acct),
                urlEnc(template),
                amountVnd,
                urlEnc(transferContent),
                urlEnc(accountName)
        );

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("bookingId", booking.getId());
        payload.put("bankId", bankId);
        payload.put("accountNo", acct);
        payload.put("accountName", accountName);
        payload.put("amount", amountVnd);
        payload.put("currency", "VND");
        payload.put("transferContent", transferContent);
        payload.put("qrImageUrl", qrUrl);
        payload.put("configured", isConfigured());
        return payload;
    }

    private static String urlEnc(String v) {
        return URLEncoder.encode(v == null ? "" : v, StandardCharsets.UTF_8);
    }
}
