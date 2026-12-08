package com.hsf.hotel.integration.payment;

import com.hsf.hotel.booking.repository.BookingRepository;
import com.hsf.hotel.exception.ApiException;
import com.hsf.hotel.integration.common.ExternalApiAuditService;
import com.hsf.hotel.integration.common.IntegrationSandboxPolicy;
import com.hsf.hotel.payment.model.Payment;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** ADR-0013: VNPay/MoMo IPN contracts and the production sandbox switch. */
class DomesticPaymentIpnTest {

    private static final String SECRET = "SUPERSECRETKEY123";

    private GatewayPaymentReconciler reconciler;
    private VnPayService vnPay;
    private MomoPaymentService momo;
    private DomesticPaymentApi api;

    @BeforeEach
    void setUp() {
        ExternalApiAuditService audit = mock(ExternalApiAuditService.class);
        reconciler = mock(GatewayPaymentReconciler.class);
        vnPay = new VnPayService("TESTTMN", SECRET, "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html",
                "http://localhost:5173", audit);
        momo = new MomoPaymentService("MOMOTEST", "ACCESS", "MOMOSECRET",
                "https://test-payment.momo.vn", "http://localhost:5173", audit);
        api = new DomesticPaymentApi(mock(BookingRepository.class), mock(VietQrService.class), vnPay, momo,
                reconciler, new IntegrationSandboxPolicy(true));
    }

    /** Builds an IPN query exactly like VNPay: sorted, URL-encoded, HMAC-SHA512. */
    private static Map<String, String> signedVnPayIpn(String txnRef, long amountVnd, String responseCode) {
        Map<String, String> p = new TreeMap<>();
        p.put("vnp_TmnCode", "TESTTMN");
        p.put("vnp_TxnRef", txnRef);
        p.put("vnp_Amount", String.valueOf(amountVnd * 100));
        p.put("vnp_ResponseCode", responseCode);
        p.put("vnp_TransactionStatus", responseCode);
        p.put("vnp_TransactionNo", "14123456");
        p.put("vnp_OrderInfo", "Thanh toan dat phong NV-42");
        StringBuilder q = new StringBuilder();
        p.forEach((k, v) -> q.append(q.isEmpty() ? "" : "&").append(k).append('=')
                .append(URLEncoder.encode(v, StandardCharsets.US_ASCII)));
        Map<String, String> signed = new HashMap<>(p);
        signed.put("vnp_SecureHash", VnPayService.hmacSha512(SECRET, q.toString()));
        return signed;
    }

    @Test
    void vnPayAnswersWithTopLevelRspCode() {
        when(reconciler.reconcile(eq(42), any(), eq("VNPAY-14123456"), eq(Payment.PaymentGateway.VNPAY), any()))
                .thenReturn(GatewayPaymentReconciler.Outcome.CONFIRMED);

        ResponseEntity<Map<String, String>> res = api.handleVnPayIpn(signedVnPayIpn("NV-42-1733650000000", 4_500_000, "00"));

        assertThat(res.getBody()).containsEntry("RspCode", "00").doesNotContainKey("data");
        verify(reconciler).reconcile(eq(42), argThat(a -> a.compareTo(new BigDecimal("4500000")) == 0),
                eq("VNPAY-14123456"), eq(Payment.PaymentGateway.VNPAY), eq(Payment.PaymentMethod.QR_CODE));
    }

    @Test
    void vnPayMapsOutcomesToSpecCodes() {
        Map<GatewayPaymentReconciler.Outcome, String> expected = Map.of(
                GatewayPaymentReconciler.Outcome.DUPLICATE, "02",
                GatewayPaymentReconciler.Outcome.NOT_PAYABLE, "02",
                GatewayPaymentReconciler.Outcome.AMOUNT_MISMATCH, "04",
                GatewayPaymentReconciler.Outcome.BOOKING_NOT_FOUND, "01");
        expected.forEach((outcome, code) -> {
            when(reconciler.reconcile(any(), any(), any(), any(), any())).thenReturn(outcome);
            assertThat(api.handleVnPayIpn(signedVnPayIpn("NV-42-1", 100, "00")).getBody())
                    .containsEntry("RspCode", code);
        });
    }

    @Test
    void vnPayRejectsTamperingAndIgnoresFailedPayments() {
        Map<String, String> tampered = signedVnPayIpn("NV-42-1", 4_500_000, "00");
        tampered.put("vnp_Amount", "100");
        assertThat(api.handleVnPayIpn(tampered).getBody()).containsEntry("RspCode", "97");

        assertThat(api.handleVnPayIpn(signedVnPayIpn("NV-42-1", 4_500_000, "24")).getBody())
                .containsEntry("RspCode", "00");
        assertThat(api.handleVnPayIpn(signedVnPayIpn("ORDER-9", 4_500_000, "00")).getBody())
                .containsEntry("RspCode", "01");
        verifyNoInteractions(reconciler);
    }

    @Test
    void momoAcknowledgesWith204AndRejectsBadSignatures() {
        Map<String, Object> ipn = new HashMap<>(Map.of(
                "partnerCode", "MOMOTEST", "orderId", "NV-42-1733650000000", "requestId", "NV-42-1733650000000",
                "amount", 4500000L, "orderInfo", "x", "orderType", "momo_wallet", "transId", 2909871234L,
                "resultCode", 0, "message", "Successful.", "payType", "qr"));
        ipn.put("responseTime", 1733650000123L);
        ipn.put("extraData", "");
        String raw = "accessKey=ACCESS&amount=4500000&extraData=&message=Successful.&orderId=NV-42-1733650000000"
                + "&orderInfo=x&orderType=momo_wallet&partnerCode=MOMOTEST&payType=qr&requestId=NV-42-1733650000000"
                + "&responseTime=1733650000123&resultCode=0&transId=2909871234";
        ipn.put("signature", MomoPaymentService.hmacSha256("MOMOSECRET", raw));

        assertThat(api.handleMomoIpn(ipn).getStatusCode().value()).isEqualTo(204);
        verify(reconciler).reconcile(eq(42), argThat(a -> a.compareTo(new BigDecimal("4500000")) == 0),
                eq("MOMO-2909871234"), eq(Payment.PaymentGateway.MOMO), eq(Payment.PaymentMethod.QR_CODE));

        ipn.put("amount", 1L);
        assertThatThrownBy(() -> api.handleMomoIpn(ipn)).isInstanceOf(ApiException.class);
    }

    @Test
    void productionRefusesMockPaymentLinks() {
        VnPayService unconfiguredVnPay = new VnPayService("", "", "https://x", "http://localhost", mock(ExternalApiAuditService.class));
        DomesticPaymentApi prod = new DomesticPaymentApi(mock(BookingRepository.class), mock(VietQrService.class),
                unconfiguredVnPay, momo, reconciler, new IntegrationSandboxPolicy(false));
        assertThatThrownBy(() -> prod.createVnPay(1, mock(HttpSession.class), mock(HttpServletRequest.class)))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @Test
    void bookingIdIsOnlyTakenFromOurOwnReferenceFormat() {
        assertThat(DomesticPaymentApi.extractBookingId("NV-42-1733650000000")).isEqualTo(42);
        assertThat(DomesticPaymentApi.extractBookingId("NV-42")).isEqualTo(42);
        assertThat(DomesticPaymentApi.extractBookingId("XNV-42-1")).isNull();
        assertThat(DomesticPaymentApi.extractBookingId("NV-99999999999-1")).isNull();
    }
}
