package com.hsf.hotel.integration.payment;

import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.booking.model.BookingStatus;
import com.hsf.hotel.booking.repository.BookingRepository;
import com.hsf.hotel.booking.service.BookingService;
import com.hsf.hotel.integration.ops.OpsAlertService;
import com.hsf.hotel.payment.model.Payment;
import com.hsf.hotel.payment.repository.PaymentRepository;
import com.hsf.hotel.payment.service.PaymentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Applies a signature-verified VNPay/MoMo payment notification to its booking
 * (ADR-0013), following the SePay rules of ADR-0009 Q4:
 * <ul>
 *   <li>the same gateway transaction is applied once ({@link Outcome#DUPLICATE});</li>
 *   <li>money that cannot confirm the booking (wrong amount, booking no longer
 *       awaiting payment) is still recorded as a PAID payment flagged for review,
 *       and operations are alerted, instead of being lost in a rollback;</li>
 *   <li>only an exact amount on a PENDING_PAYMENT booking confirms it.</li>
 * </ul>
 * Business outcomes never throw, so the recorded payment always commits.
 */
@Service
public class GatewayPaymentReconciler {

    private static final Logger log = LoggerFactory.getLogger(GatewayPaymentReconciler.class);

    public enum Outcome { CONFIRMED, DUPLICATE, BOOKING_NOT_FOUND, INVALID_AMOUNT, AMOUNT_MISMATCH, NOT_PAYABLE }

    private final BookingRepository bookingRepository;
    private final BookingService bookingService;
    private final PaymentRepository paymentRepository;
    private final PaymentService paymentService;
    private OpsAlertService opsAlertService;

    public GatewayPaymentReconciler(BookingRepository bookingRepository,
                                    BookingService bookingService,
                                    PaymentRepository paymentRepository,
                                    PaymentService paymentService) {
        this.bookingRepository = bookingRepository;
        this.bookingService = bookingService;
        this.paymentRepository = paymentRepository;
        this.paymentService = paymentService;
    }

    @Autowired(required = false)
    public void setOpsAlertService(OpsAlertService opsAlertService) {
        this.opsAlertService = opsAlertService;
    }

    @Transactional
    public Outcome reconcile(Integer bookingId, BigDecimal amount, String transactionRef,
                             Payment.PaymentGateway gateway, Payment.PaymentMethod method) {
        Booking booking = bookingRepository.findByIdForUpdate(bookingId).orElse(null);
        if (booking == null) {
            log.warn("{} payment {} references missing booking #{}", gateway, transactionRef, bookingId);
            return Outcome.BOOKING_NOT_FOUND;
        }
        if (paymentRepository.findByTransactionRef(transactionRef).isPresent()) {
            log.info("{} payment {} already applied; ignoring replay", gateway, transactionRef);
            return Outcome.DUPLICATE;
        }
        if (amount == null || amount.signum() <= 0) {
            log.warn("{} payment {} for booking #{} has no positive amount", gateway, transactionRef, bookingId);
            return Outcome.INVALID_AMOUNT;
        }

        BigDecimal expected = booking.getTotalPrice() != null ? booking.getTotalPrice() : BigDecimal.ZERO;
        String source = gateway.getDisplayName() + " IPN";
        if (expected.compareTo(amount) != 0) {
            paymentService.recordUnappliedTransfer(booking, amount, transactionRef, gateway, method,
                    "Auto recorded via " + source,
                    "Amount mismatch: booking total " + expected + " VND, received " + amount + " VND; booking not confirmed");
            alert(gateway + "_MISMATCH", "Booking #" + bookingId + " lệch tiền " + gateway.getDisplayName()
                    + ": cần " + expected + " VND, nhận " + amount + " VND (ref " + transactionRef + ")", transactionRef);
            return Outcome.AMOUNT_MISMATCH;
        }
        if (booking.getStatus() != BookingStatus.PENDING_PAYMENT) {
            paymentService.recordUnappliedTransfer(booking, amount, transactionRef, gateway, method,
                    "Auto recorded via " + source,
                    "Late or duplicate payment while booking was " + booking.getStatus() + " - manual review/refund required");
            alert(gateway + "_LATE_PAYMENT", "Booking #" + bookingId + " nhận " + amount + " VND qua "
                    + gateway.getDisplayName() + " khi đơn đang " + booking.getStatus() + " (ref " + transactionRef + ")",
                    transactionRef);
            return Outcome.NOT_PAYABLE;
        }

        Payment payment = new Payment(booking, amount, method, Payment.PaymentStatus.PAID, transactionRef);
        payment.setGateway(gateway);
        payment.setCurrency("VND");
        payment.setCreatedAt(LocalDateTime.now());
        payment.setCompletedAt(LocalDateTime.now());
        payment.setNotes("Auto confirmed via " + source);
        paymentRepository.save(payment);
        bookingService.confirmPayment(booking.getId(), transactionRef, amount);
        log.info("Booking #{} confirmed by {} payment {}", bookingId, gateway, transactionRef);
        return Outcome.CONFIRMED;
    }

    private void alert(String category, String message, String reference) {
        log.warn("[{}] {}", category, message);
        if (opsAlertService != null) {
            opsAlertService.sendAlert(category, message, reference);
        }
    }
}
