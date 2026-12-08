package com.hsf.hotel.integration.payment;

import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.booking.model.BookingStatus;
import com.hsf.hotel.booking.repository.BookingRepository;
import com.hsf.hotel.config.ApiPaths;
import com.hsf.hotel.config.ApiResponse;
import com.hsf.hotel.config.ErrorCodes;
import com.hsf.hotel.config.GatewayCallback;
import com.hsf.hotel.exception.ApiException;
import com.hsf.hotel.exception.BusinessRuleException;
import com.hsf.hotel.exception.ForbiddenException;
import com.hsf.hotel.exception.ResourceNotFoundException;
import com.hsf.hotel.integration.common.IntegrationSandboxPolicy;
import com.hsf.hotel.payment.model.Payment;
import com.hsf.hotel.security.ClientIpResolver;
import com.hsf.hotel.user.model.User;
import com.hsf.hotel.user.model.UserRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Domestic Vietnam payment endpoints: Dynamic VietQR, VNPay, and MoMo (checkout + IPN webhooks).
 * IPNs are signature-verified, then applied by {@link GatewayPaymentReconciler} (ADR-0013).
 */
@com.hsf.hotel.config.ApiController
@RequestMapping(ApiPaths.V1 + "/payments")
public class DomesticPaymentApi {

    private static final Logger log = LoggerFactory.getLogger(DomesticPaymentApi.class);
    private static final Pattern BOOKING_ID_PATTERN = Pattern.compile("^NV-(\\d{1,9})(?:-|$)");

    private final BookingRepository bookingRepository;
    private final VietQrService vietQrService;
    private final VnPayService vnPayService;
    private final MomoPaymentService momoPaymentService;
    private final GatewayPaymentReconciler reconciler;
    private final IntegrationSandboxPolicy sandboxPolicy;

    public DomesticPaymentApi(BookingRepository bookingRepository,
                              VietQrService vietQrService,
                              VnPayService vnPayService,
                              MomoPaymentService momoPaymentService,
                              GatewayPaymentReconciler reconciler,
                              IntegrationSandboxPolicy sandboxPolicy) {
        this.bookingRepository = bookingRepository;
        this.vietQrService = vietQrService;
        this.vnPayService = vnPayService;
        this.momoPaymentService = momoPaymentService;
        this.reconciler = reconciler;
        this.sandboxPolicy = sandboxPolicy;
    }

    /**
     * Domestic methods a guest can use right now, in display order. A method is listed when it is
     * configured, or when sandbox mode lets it fall back to its mock flow ({@code sandbox: true});
     * the prod profile therefore never offers a gateway that would answer 503.
     */
    @GetMapping("/domestic/methods")
    public ResponseEntity<ApiResponse<Map<String, Object>>> domesticMethods() {
        List<Map<String, Object>> methods = new ArrayList<>();
        addMethod(methods, "VIETQR", vietQrService.isConfigured());
        addMethod(methods, "VNPAY", vnPayService.isConfigured());
        addMethod(methods, "MOMO", momoPaymentService.isConfigured());
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .body(ApiResponse.ok(Map.of("methods", methods)));
    }

    private void addMethod(List<Map<String, Object>> methods, String code, boolean configured) {
        if (configured || sandboxPolicy.isSandboxEnabled()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("method", code);
            m.put("sandbox", !configured);
            methods.add(m);
        }
    }

    @GetMapping("/vietqr/{bookingId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getVietQr(
            @PathVariable Integer bookingId, HttpSession session) {
        // Without a real account the QR would point at a placeholder account number.
        sandboxPolicy.requireConfiguredOrSandbox(vietQrService.isConfigured(), "VietQR");
        Booking booking = loadPayableBooking(bookingId, session);
        return ResponseEntity.ok(ApiResponse.ok(vietQrService.generateQrForBooking(booking)));
    }

    @PostMapping("/vnpay/{bookingId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createVnPay(
            @PathVariable Integer bookingId, HttpSession session, HttpServletRequest request) {
        sandboxPolicy.requireConfiguredOrSandbox(vnPayService.isConfigured(), "VNPay");
        Booking booking = loadPayableBooking(bookingId, session);
        return ResponseEntity.ok(ApiResponse.ok(vnPayService.createPaymentUrl(booking, ClientIpResolver.resolve(request))));
    }

    @PostMapping("/momo/{bookingId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createMomo(
            @PathVariable Integer bookingId, HttpSession session) {
        sandboxPolicy.requireConfiguredOrSandbox(momoPaymentService.isConfigured(), "MoMo");
        Booking booking = loadPayableBooking(bookingId, session);
        return ResponseEntity.ok(ApiResponse.ok(momoPaymentService.createPayment(booking)));
    }

    /**
     * VNPay IPN (server-to-server). Response codes follow the VNPay merchant spec:
     * 00 confirmed, 01 order not found, 02 already confirmed, 04 invalid amount,
     * 97 invalid checksum. The body must be top-level JSON, not the API envelope.
     */
    @GetMapping("/webhook/vnpay")
    @GatewayCallback("VNPay IPN: top-level {RspCode, Message}")
    public ResponseEntity<Map<String, String>> handleVnPayIpn(@RequestParam Map<String, String> params) {
        if (!vnPayService.verifyIpnSignature(params)) {
            return vnPay("97", "Invalid Checksum");
        }
        String txnRef = params.get("vnp_TxnRef");
        Integer bookingId = extractBookingId(txnRef);
        if (bookingId == null) {
            return vnPay("01", "Order not Found");
        }
        BigDecimal amount;
        try {
            amount = new BigDecimal(params.getOrDefault("vnp_Amount", "")).movePointLeft(2);
        } catch (NumberFormatException e) {
            return vnPay("04", "Invalid Amount");
        }
        boolean paid = "00".equals(params.get("vnp_ResponseCode"))
                && "00".equals(params.getOrDefault("vnp_TransactionStatus", "00"));
        if (!paid) {
            log.info("VNPay reported unsuccessful payment {} (code {}) for booking #{}",
                    txnRef, params.get("vnp_ResponseCode"), bookingId);
            return vnPay("00", "Confirm Success");
        }
        String transactionNo = params.get("vnp_TransactionNo");
        String ref = "VNPAY-" + (transactionNo != null && !transactionNo.isBlank() && !"0".equals(transactionNo)
                ? transactionNo : txnRef);

        GatewayPaymentReconciler.Outcome outcome = reconciler.reconcile(bookingId, amount, ref,
                Payment.PaymentGateway.VNPAY, Payment.PaymentMethod.QR_CODE);
        return switch (outcome) {
            case CONFIRMED -> vnPay("00", "Confirm Success");
            case DUPLICATE, NOT_PAYABLE -> vnPay("02", "Order already confirmed");
            case BOOKING_NOT_FOUND -> vnPay("01", "Order not Found");
            case INVALID_AMOUNT, AMOUNT_MISMATCH -> vnPay("04", "Invalid Amount");
        };
    }

    /** MoMo IPN (AIO v2): partner acknowledges with HTTP 204 once the notification is handled. */
    @PostMapping("/webhook/momo")
    @GatewayCallback("MoMo IPN: HTTP 204 No Content")
    public ResponseEntity<Void> handleMomoIpn(@RequestBody Map<String, Object> payload) {
        if (!momoPaymentService.verifyIpnSignature(payload)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHORIZED, "Invalid MoMo signature");
        }
        String orderId = String.valueOf(payload.getOrDefault("orderId", ""));
        if (!"0".equals(String.valueOf(payload.get("resultCode")))) {
            log.info("MoMo reported unsuccessful payment {} (resultCode {})", orderId, payload.get("resultCode"));
            return ResponseEntity.noContent().build();
        }
        Integer bookingId = extractBookingId(orderId);
        if (bookingId == null) {
            log.warn("MoMo IPN with unrecognised orderId {}", orderId);
            return ResponseEntity.noContent().build();
        }
        BigDecimal amount;
        try {
            amount = new BigDecimal(String.valueOf(payload.get("amount")));
        } catch (NumberFormatException e) {
            log.warn("MoMo IPN {} has a non-numeric amount", orderId);
            return ResponseEntity.noContent().build();
        }
        Object transId = payload.get("transId");
        String ref = "MOMO-" + (transId != null && !String.valueOf(transId).isBlank() ? transId : orderId);
        reconciler.reconcile(bookingId, amount, ref, Payment.PaymentGateway.MOMO, Payment.PaymentMethod.QR_CODE);
        return ResponseEntity.noContent().build();
    }

    private static ResponseEntity<Map<String, String>> vnPay(String code, String message) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("RspCode", code);
        body.put("Message", message);
        return ResponseEntity.ok(body);
    }

    /** Owner (or staff) of a booking that is still waiting for payment and whose hold has not run out. */
    private Booking loadPayableBooking(Integer bookingId, HttpSession session) {
        User user = (User) session.getAttribute("user");
        if (user == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHORIZED, "Vui lòng đăng nhập");
        }
        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn đặt phòng #" + bookingId));
        boolean isStaff = user.getRoleEnum().includes(UserRole.STAFF);
        if (!isStaff && (booking.getUser() == null || !booking.getUser().getId().equals(user.getId()))) {
            throw new ForbiddenException("Bạn không có quyền truy cập đơn đặt phòng này");
        }
        if (booking.getStatus() != BookingStatus.PENDING_PAYMENT) {
            throw new ApiException(HttpStatus.CONFLICT, ErrorCodes.INVALID_BOOKING_STATE,
                    "Đơn không còn ở trạng thái chờ thanh toán");
        }
        // The expiry job runs periodically; until it does, an expired hold is still PENDING_PAYMENT.
        if (booking.getHoldExpiresAt() != null && booking.getHoldExpiresAt().isBefore(LocalDateTime.now())) {
            throw new BusinessRuleException("HOLD_EXPIRED", "Đơn giữ chỗ đã hết hạn, vui lòng đặt lại");
        }
        return booking;
    }

    static Integer extractBookingId(String ref) {
        if (ref == null) return null;
        Matcher m = BOOKING_ID_PATTERN.matcher(ref.trim());
        return m.find() ? Integer.valueOf(m.group(1)) : null;
    }
}
