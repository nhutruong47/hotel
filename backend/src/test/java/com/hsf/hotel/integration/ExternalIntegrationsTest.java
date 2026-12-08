package com.hsf.hotel.integration;

import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.integration.captcha.TurnstileService;
import com.hsf.hotel.integration.common.ExternalApiAuditService;
import com.hsf.hotel.integration.compliance.EkycService;
import com.hsf.hotel.integration.fx.ExchangeRateService;
import com.hsf.hotel.integration.messaging.ZaloZnsService;
import com.hsf.hotel.integration.ota.OtaCalendarSyncService;
import com.hsf.hotel.integration.payment.MomoPaymentService;
import com.hsf.hotel.integration.payment.VietQrService;
import com.hsf.hotel.integration.payment.VnPayService;
import com.hsf.hotel.integration.weather.WeatherService;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ExternalIntegrationsTest {

    @Test
    void vietQrGeneratesExactAmountAndBookingMemo() {
        VietQrService svc = new VietQrService("MB", "123456789", "NHU VILLAS", "compact2");
        Booking b = new Booking();
        b.setId(42);
        b.setTotalPrice(new BigDecimal("4500000"));

        Map<String, Object> qr = svc.generateQrForBooking(b);
        assertThat(qr.get("configured")).isEqualTo(true);
        assertThat(qr.get("transferContent")).isEqualTo("NV-42");
        assertThat(String.valueOf(qr.get("qrImageUrl")))
                .contains("MB-123456789-compact2.png")
                .contains("amount=4500000")
                .contains("addInfo=NV-42");
    }

    @Test
    void vnPaySignsAndVerifiesIpnRoundTrip() {
        ExternalApiAuditService audit = Mockito.mock(ExternalApiAuditService.class);
        VnPayService vnPay = new VnPayService("TESTTMN", "SUPERSECRETKEY123",
                "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html", "http://localhost:5173", audit);

        Booking b = new Booking();
        b.setId(77);
        b.setTotalPrice(new BigDecimal("2000000"));

        Map<String, Object> created = vnPay.createPaymentUrl(b, "127.0.0.1");
        String url = String.valueOf(created.get("paymentUrl"));
        assertThat(url).contains("vnp_SecureHash=").contains("vnp_Amount=200000000");

        // Extract query params and verify signature
        String query = url.substring(url.indexOf('?') + 1);
        Map<String, String> params = new HashMap<>();
        for (String pair : query.split("&")) {
            String[] kv = pair.split("=", 2);
            params.put(kv[0], java.net.URLDecoder.decode(kv[1], java.nio.charset.StandardCharsets.UTF_8));
        }
        assertThat(vnPay.verifyIpnSignature(params)).isTrue();
        params.put("vnp_Amount", "999999");
        assertThat(vnPay.verifyIpnSignature(params)).isFalse();
    }

    @Test
    void momoFallbackWhenUnconfiguredReturnsSafeMock() {
        ExternalApiAuditService audit = Mockito.mock(ExternalApiAuditService.class);
        MomoPaymentService momo = new MomoPaymentService("", "", "", "https://test-payment.momo.vn", "http://localhost:5173", audit);
        Booking b = new Booking();
        b.setId(15);
        b.setTotalPrice(new BigDecimal("1500000"));

        Map<String, Object> res = momo.createPayment(b);
        assertThat(res.get("configured")).isEqualTo(false);
        assertThat(String.valueOf(res.get("payUrl"))).contains("gateway=momo&mock=true&bookingId=15");
    }

    @Test
    void turnstileBypassesSafelyWhenDisabled() {
        ExternalApiAuditService audit = Mockito.mock(ExternalApiAuditService.class);
        TurnstileService ts = new TurnstileService(false, "", "", "https://challenges.cloudflare.com/turnstile/v0/siteverify", audit);
        assertThat(ts.isEnabled()).isFalse();
        assertThat(ts.verify(null, "127.0.0.1", "register")).isTrue();
    }

    @Test
    void zaloNormalizesVietnamesePhoneNumbers() {
        assertThat(ZaloZnsService.normalizeVietnamPhone("0901-234-567")).isEqualTo("84901234567");
        assertThat(ZaloZnsService.normalizeVietnamPhone("+84 912 345 678")).isEqualTo("84912345678");
    }

    @Test
    void ekycMasksIdNumbersProperly() {
        assertThat(EkycService.maskIdNumber("079095012345")).isEqualTo("********2345");
        assertThat(EkycService.maskIdNumber("123")).isEqualTo("****");
    }

    @Test
    void fxRatesAndDalatWeatherProvideSafeFallbacks() {
        ExchangeRateService fx = new ExchangeRateService("", "");
        assertThat(fx.getCurrentRates().rates()).containsKeys("VND", "USD", "EUR", "KRW");

        WeatherService weather = new WeatherService("", "https://api.openweathermap.org");
        Map<String, Object> w = weather.getDalatWeather();
        assertThat(w.get("location")).isEqualTo("Hồ Tuyền Lâm, Đà Lạt");
        assertThat(weather.getWeatherPromptSummary()).contains("Hồ Tuyền Lâm");
    }
}
