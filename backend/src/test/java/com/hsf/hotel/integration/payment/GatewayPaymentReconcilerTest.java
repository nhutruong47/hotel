package com.hsf.hotel.integration.payment;

import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.booking.model.BookingStatus;
import com.hsf.hotel.booking.repository.BookingRepository;
import com.hsf.hotel.booking.service.BookingService;
import com.hsf.hotel.integration.ops.OpsAlertService;
import com.hsf.hotel.payment.model.Payment;
import com.hsf.hotel.payment.repository.PaymentRepository;
import com.hsf.hotel.payment.service.PaymentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;

import static com.hsf.hotel.integration.payment.GatewayPaymentReconciler.Outcome.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * ADR-0013: a verified VNPay/MoMo payment is never lost. Before the fix a wrong
 * amount made confirmPayment throw, rolling back the payment row with no alert,
 * and a payment for an expired booking was stored as a normal PAID payment.
 */
class GatewayPaymentReconcilerTest {

    private BookingRepository bookings;
    private BookingService bookingService;
    private PaymentRepository payments;
    private PaymentService paymentService;
    private OpsAlertService alerts;
    private GatewayPaymentReconciler reconciler;
    private Booking booking;

    @BeforeEach
    void setUp() {
        bookings = mock(BookingRepository.class);
        bookingService = mock(BookingService.class);
        payments = mock(PaymentRepository.class);
        paymentService = mock(PaymentService.class);
        alerts = mock(OpsAlertService.class);
        reconciler = new GatewayPaymentReconciler(bookings, bookingService, payments, paymentService);
        reconciler.setOpsAlertService(alerts);

        booking = new Booking();
        booking.setId(42);
        booking.setStatus(BookingStatus.PENDING_PAYMENT);
        booking.setTotalPrice(new BigDecimal("4500000"));
        when(bookings.findByIdForUpdate(42)).thenReturn(Optional.of(booking));
        when(payments.findByTransactionRef(anyString())).thenReturn(Optional.empty());
    }

    private GatewayPaymentReconciler.Outcome pay(String amount) {
        return reconciler.reconcile(42, new BigDecimal(amount), "VNPAY-1001",
                Payment.PaymentGateway.VNPAY, Payment.PaymentMethod.QR_CODE);
    }

    @Test
    void exactAmountOnPendingBookingConfirmsIt() {
        assertThat(pay("4500000.00")).isEqualTo(CONFIRMED);
        verify(payments).save(argThat(p -> p.getGateway() == Payment.PaymentGateway.VNPAY
                && "VNPAY-1001".equals(p.getTransactionRef())));
        verify(bookingService).confirmPayment(eq(42), eq("VNPAY-1001"), any());
        verifyNoInteractions(alerts);
    }

    @Test
    void wrongAmountIsRecordedForReviewAndAlertedButNotConfirmed() {
        assertThat(pay("4000000")).isEqualTo(AMOUNT_MISMATCH);
        verify(paymentService).recordUnappliedTransfer(eq(booking), eq(new BigDecimal("4000000")), eq("VNPAY-1001"),
                eq(Payment.PaymentGateway.VNPAY), eq(Payment.PaymentMethod.QR_CODE), anyString(), contains("Amount mismatch"));
        verify(bookingService, never()).confirmPayment(any(), any(), any());
        verify(alerts).sendAlert(eq("VNPAY_MISMATCH"), anyString(), eq("VNPAY-1001"));
    }

    @Test
    void paymentForABookingNoLongerAwaitingPaymentIsFlagged() {
        booking.setStatus(BookingStatus.EXPIRED);
        assertThat(pay("4500000")).isEqualTo(NOT_PAYABLE);
        verify(paymentService).recordUnappliedTransfer(any(), any(), eq("VNPAY-1001"), any(), any(), anyString(),
                contains("EXPIRED"));
        verify(bookingService, never()).confirmPayment(any(), any(), any());
        verify(alerts).sendAlert(eq("VNPAY_LATE_PAYMENT"), anyString(), anyString());
    }

    @Test
    void replayedNotificationIsIgnored() {
        when(payments.findByTransactionRef("VNPAY-1001")).thenReturn(Optional.of(new Payment()));
        assertThat(pay("4500000")).isEqualTo(DUPLICATE);
        verify(payments, never()).save(any());
        verifyNoInteractions(paymentService);
        verify(bookingService, never()).confirmPayment(any(), any(), any());
    }

    @Test
    void unknownBookingAndNonPositiveAmountsChangeNothing() {
        assertThat(reconciler.reconcile(999, BigDecimal.TEN, "R", Payment.PaymentGateway.MOMO,
                Payment.PaymentMethod.QR_CODE)).isEqualTo(BOOKING_NOT_FOUND);
        assertThat(pay("0")).isEqualTo(INVALID_AMOUNT);
        verify(payments, never()).save(any());
        verifyNoInteractions(paymentService);
    }
}
