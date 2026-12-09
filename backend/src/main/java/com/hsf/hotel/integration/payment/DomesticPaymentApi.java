package com.hsf.hotel.integration.payment;

import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.booking.model.BookingStatus;
import com.hsf.hotel.booking.repository.BookingRepository;
import com.hsf.hotel.booking.service.BookingService;
import com.hsf.hotel.config.ApiPaths;
import com.hsf.hotel.config.ApiResponse;
import com.hsf.hotel.config.ErrorCodes;
import com.hsf.hotel.exception.ApiException;
import com.hsf.hotel.exception.ForbiddenException;
import com.hsf.hotel.exception.ResourceNotFoundException;
import com.hsf.hotel.payment.model.Payment;
import com.hsf.hotel.payment.repository.PaymentRepository;
import com.hsf.hotel.user.model.User;
import com.hsf.hotel.user.model.UserRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Domestic Vietnam payment endpoints: Dynamic VietQR, VNPay, and MoMo (checkout + IPN webhooks).
 */
@com.hsf.hotel.config.ApiController
@RequestMapping(ApiPaths.V1 + "/payments")
public class DomesticPaymentApi {

    private static final Logger log = LoggerFactory.getLogger(DomesticPaymentApi.class);
    private static final Pattern BOOKING_ID_PATTERN = Pattern.compile("NV-(\\d+)");

    private final BookingRepository bookingRepository;
    private final BookingService bookingService;
    private final PaymentRepository paymentRepository;
    private final VietQrService vietQrService;
    private final VnPayService vnPayService;
    private final MomoPaymentService momoPaymentService;

    public DomesticPaymentApi(BookingRepository bookingRepository,
                              BookingService bookingService,
                              PaymentRepository paymentRepository,
                              VietQrService vietQrService,
                              VnPayService vnPayService,
                              MomoPaymentService momoPaymentService) {
        this.bookingRepository = bookingRepository;
        this.bookingService = bookingService;
        this.paymentRepository = paymentRepository;
        this.vietQrService = vietQrService;
        this.vnPayService = vnPayService;
        this.momoPaymentService = momoPaymentService;
    }

    @GetMapping("/vietqr/{bookingId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getVietQr(
            @PathVariable Integer bookingId, HttpSession session) {
        Booking booking = loadAuthorizedBooking(bookingId, session);
        return ResponseEntity.ok(ApiResponse.ok(vietQrService.generateQrForBooking(booking)));
    }

    @PostMapping("/vnpay/{bookingId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createVnPay(
            @PathVariable Integer bookingId, HttpSession session, HttpServletRequest request) {
        Booking booking = loadAuthorizedBooking(bookingId, session);
        return ResponseEntity.ok(ApiResponse.ok(vnPayService.createPaymentUrl(booking, request.getRemoteAddr())));
    }

    @PostMapping("/momo/{bookingId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createMomo(
            @PathVariable Integer bookingId, HttpSession session) {
        Booking booking = loadAuthorizedBooking(bookingId, session);
        return ResponseEntity.ok(ApiResponse.ok(momoPaymentService.createPayment(booking)));
    }

    @GetMapping("/webhook/vnpay")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, String>>> handleVnPayIpn(@RequestParam Map<String, String> params) {
        if (!vnPayService.verifyIpnSignature(params)) {
            return ResponseEntity.ok(ApiResponse.ok(Map.of("RspCode", "97", "Message", "Invalid Checksum")));
        }
        String responseCode = params.get("vnp_ResponseCode");
        String txnRef = params.get("vnp_TxnRef");
        String transNo = params.getOrDefault("vnp_TransactionNo", txnRef);
        long rawAmount = Long.parseLong(params.getOrDefault("vnp_Amount", "0")) / 100L;

        if (!"00".equals(responseCode)) {
            return ResponseEntity.ok(ApiResponse.ok(Map.of("RspCode", "00", "Message", "Acknowledged non-success")));
        }

        Integer bookingId = extractBookingId(txnRef);
        if (bookingId == null) {
            return ResponseEntity.ok(ApiResponse.ok(Map.of("RspCode", "01", "Message", "Order not Found")));
        }

        reconcileGatewayPayment(bookingId, BigDecimal.valueOf(rawAmount),
                "VNPAY-" + transNo, Payment.PaymentGateway.VNPAY, Payment.PaymentMethod.QR_CODE);
        return ResponseEntity.ok(ApiResponse.ok(Map.of("RspCode", "00", "Message", "Confirm Success")));
    }

    @PostMapping("/webhook/momo")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> handleMomoIpn(@RequestBody Map<String, Object> payload) {
        if (!momoPaymentService.verifyIpnSignature(payload)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHORIZED, "Invalid MoMo signature");
        }
        int resultCode = Integer.parseInt(String.valueOf(payload.getOrDefault("resultCode", "-1")));
        if (resultCode != 0) {
            return ResponseEntity.ok(ApiResponse.ok(Map.of("acknowledged", true, "paid", false)));
        }
        String orderId = String.valueOf(payload.getOrDefault("orderId", ""));
        String transId = String.valueOf(payload.getOrDefault("transId", orderId));
        BigDecimal amount = new BigDecimal(String.valueOf(payload.getOrDefault("amount", "0")));
        Integer bookingId = extractBookingId(orderId);
        if (bookingId != null) {
            reconcileGatewayPayment(bookingId, amount, "MOMO-" + transId,
                    Payment.PaymentGateway.MOMO, Payment.PaymentMethod.QR_CODE);
        }
        return ResponseEntity.ok(ApiResponse.ok(Map.of("acknowledged", true, "paid", bookingId != null)));
    }

    private void reconcileGatewayPayment(Integer bookingId, BigDecimal amount, String transactionRef,
                                         Payment.PaymentGateway gateway, Payment.PaymentMethod method) {
        Optional<Booking> opt = bookingRepository.findByIdForUpdate(bookingId);
        if (opt.isEmpty()) return;
        Booking booking = opt.get();

        if (paymentRepository.findByTransactionRef(transactionRef).isPresent()) {
            log.info("Idempotent {} IPN ignored for ref {}", gateway, transactionRef);
            return;
        }
        Payment p = new Payment(booking, amount, method, Payment.PaymentStatus.PAID, transactionRef);
        p.setGateway(gateway);
        p.setCurrency("VND");
        p.setCompletedAt(LocalDateTime.now());
        p.setNotes("Auto confirmed via " + gateway.getDisplayName() + " IPN");
        paymentRepository.save(p);

        if (booking.getStatus() == BookingStatus.PENDING_PAYMENT) {
            bookingService.confirmPayment(booking.getId(), transactionRef, amount);
        }
    }

    private Booking loadAuthorizedBooking(Integer bookingId, HttpSession session) {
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
        return booking;
    }

    private static Integer extractBookingId(String ref) {
        if (ref == null) return null;
        Matcher m = BOOKING_ID_PATTERN.matcher(ref);
        return m.find() ? Integer.parseInt(m.group(1)) : null;
    }
}
