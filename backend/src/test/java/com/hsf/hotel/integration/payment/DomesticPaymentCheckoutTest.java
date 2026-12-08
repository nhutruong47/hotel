package com.hsf.hotel.integration.payment;

import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.booking.model.BookingStatus;
import com.hsf.hotel.booking.repository.BookingRepository;
import com.hsf.hotel.config.ApiResponse;
import com.hsf.hotel.exception.ApiException;
import com.hsf.hotel.integration.common.ExternalApiAuditService;
import com.hsf.hotel.integration.common.IntegrationSandboxPolicy;
import com.hsf.hotel.user.model.User;
import com.hsf.hotel.user.model.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;

import java.math.BigDecimal;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * ADR-0013 addendum: what the booking pages' DomesticPaymentPanel can rely on: the list of
 * usable methods, no placeholder QR in production, no checkout for an expired hold, and a
 * VNPay link that neither outlives the hold nor carries the proxy's IP.
 */
class DomesticPaymentCheckoutTest {

    private static final String SECRET = "SUPERSECRETKEY123";

    private final ExternalApiAuditService audit = mock(ExternalApiAuditService.class);
    private BookingRepository bookings;
    private VietQrService vietQr;
    private VnPayService vnPay;
    private MomoPaymentService momo;
    private Booking booking;
    private MockHttpSession guestSession;

    @BeforeEach
    void setUp() {
        bookings = mock(BookingRepository.class);
        vietQr = new VietQrService("MB", "0123456789", "NHU VILLAS RESORT", "compact2");
        vnPay = new VnPayService("TESTTMN", SECRET, "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html",
                "https://villas.example", audit);
        momo = unconfiguredMomo();

        User guest = new User();
        guest.setId(7);
        guest.setRole(UserRole.USER);
        guestSession = new MockHttpSession();
        guestSession.setAttribute("user", guest);

        booking = new Booking();
        booking.setId(42);
        booking.setUser(guest);
        booking.setStatus(BookingStatus.PENDING_PAYMENT);
        booking.setTotalPrice(new BigDecimal("4500000"));
        booking.setHoldExpiresAt(LocalDateTime.now().plusMinutes(10));
        when(bookings.findById(42)).thenReturn(Optional.of(booking));
    }

    private MomoPaymentService unconfiguredMomo() {
        return new MomoPaymentService("", "", "", "https://test-payment.momo.vn", "https://villas.example", audit);
    }

    private DomesticPaymentApi api(VietQrService qr, boolean sandbox) {
        return new DomesticPaymentApi(bookings, qr, vnPay, momo, mock(GatewayPaymentReconciler.class),
                new IntegrationSandboxPolicy(sandbox));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> methods(DomesticPaymentApi api) {
        ResponseEntity<ApiResponse<Map<String, Object>>> res = api.domesticMethods();
        assertThat(res.getHeaders().getCacheControl()).isEqualTo("no-store");
        return (List<Map<String, Object>>) res.getBody().getData().get("methods");
    }

    @Test
    void productionListsOnlyConfiguredMethods() {
        assertThat(methods(api(vietQr, false)))
                .containsExactly(Map.of("method", "VIETQR", "sandbox", false), Map.of("method", "VNPAY", "sandbox", false));
    }

    @Test
    void sandboxAlsoListsUnconfiguredMethodsMarkedAsSandbox() {
        assertThat(methods(api(vietQr, true))).containsExactly(
                Map.of("method", "VIETQR", "sandbox", false),
                Map.of("method", "VNPAY", "sandbox", false),
                Map.of("method", "MOMO", "sandbox", true));
    }

    @Test
    void productionNeverHandsOutAPlaceholderQr() {
        VietQrService unconfigured = new VietQrService("MB", "", "NHU VILLAS RESORT", "compact2");

        assertThatThrownBy(() -> api(unconfigured, false).getVietQr(42, guestSession))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(e.getCode()).isEqualTo("INTEGRATION_NOT_CONFIGURED");
                });
        assertThat(methods(api(unconfigured, false))).extracting(m -> m.get("method")).doesNotContain("VIETQR");
    }

    @Test
    void configuredQrCarriesTheBookingReferenceAndAmount() {
        Map<String, Object> qr = api(vietQr, false).getVietQr(42, guestSession).getBody().getData();

        assertThat(qr).containsEntry("configured", true)
                .containsEntry("transferContent", "NV-42")
                .containsEntry("amount", 4_500_000L)
                .containsEntry("accountNo", "0123456789");
    }

    @Test
    void expiredHoldIsRefusedBeforeTheSweeperRuns() {
        booking.setHoldExpiresAt(LocalDateTime.now().minusSeconds(1));
        DomesticPaymentApi api = api(vietQr, false);

        assertThatThrownBy(() -> api.getVietQr(42, guestSession))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("HOLD_EXPIRED"));
        assertThatThrownBy(() -> api.createVnPay(42, guestSession, new MockHttpServletRequest()))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("HOLD_EXPIRED"));
    }

    @Test
    void otherGuestsCannotOpenTheCheckout() {
        User stranger = new User();
        stranger.setId(8);
        stranger.setRole(UserRole.USER);
        MockHttpSession strangerSession = new MockHttpSession();
        strangerSession.setAttribute("user", stranger);

        assertThatThrownBy(() -> api(vietQr, false).getVietQr(42, strangerSession))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThatThrownBy(() -> api(vietQr, false).getVietQr(42, new MockHttpSession()))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    void vnPayLinkUsesTheGuestIpBehindTheProxyAndEndsWithTheHold() {
        LocalDateTime holdEnd = LocalDateTime.now().plusMinutes(5).withNano(0);
        booking.setHoldExpiresAt(holdEnd);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("X-Forwarded-For", "203.0.113.7, 10.0.0.2");

        Map<String, Object> res = api(vietQr, false).createVnPay(42, guestSession, request).getBody().getData();
        Map<String, String> query = query((String) res.get("paymentUrl"));

        assertThat(query).containsEntry("vnp_IpAddr", "203.0.113.7")
                .containsEntry("vnp_ReturnUrl", "https://villas.example/booking/success?gateway=vnpay")
                .containsEntry("vnp_ExpireDate", holdEnd.atZone(ZoneId.systemDefault())
                        .withZoneSameInstant(ZoneId.of("Asia/Ho_Chi_Minh"))
                        .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss")));
    }

    @Test
    void vnPayKeepsItsOwnWindowWhenTheHoldIsLonger() {
        ZonedDateTime now = ZonedDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        booking.setHoldExpiresAt(LocalDateTime.now().plusHours(2));
        assertThat(VnPayService.expiry(now, booking)).isEqualTo(now.plusMinutes(VnPayService.CHECKOUT_MINUTES));

        booking.setHoldExpiresAt(null);
        assertThat(VnPayService.expiry(now, booking)).isEqualTo(now.plusMinutes(VnPayService.CHECKOUT_MINUTES));
    }

    private static Map<String, String> query(String url) {
        Map<String, String> out = new HashMap<>();
        for (String pair : url.substring(url.indexOf('?') + 1).split("&")) {
            String[] kv = pair.split("=", 2);
            out.put(kv[0], kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "");
        }
        return out;
    }
}
