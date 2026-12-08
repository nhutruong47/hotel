package com.hsf.hotel.it;

import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.booking.model.BookingStatus;
import com.hsf.hotel.booking.repository.BookingRepository;
import com.hsf.hotel.booking.service.BookingService;
import com.hsf.hotel.integration.payment.GatewayPaymentReconciler;
import com.hsf.hotel.notification.service.NotificationProducer;
import com.hsf.hotel.payment.model.Payment;
import com.hsf.hotel.payment.repository.PaymentRepository;
import com.hsf.hotel.room.model.Room;
import com.hsf.hotel.room.model.RoomTypeEntity;
import com.hsf.hotel.room.repository.RoomRepository;
import com.hsf.hotel.room.repository.RoomTypeRepository;
import com.hsf.hotel.user.model.User;
import com.hsf.hotel.user.model.UserRole;
import com.hsf.hotel.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * ADR-0013 on real PostgreSQL: MoMo payments pass the V17/V26 gateway CHECK, a
 * wrong amount is kept (flagged) instead of rolled back, and a replay is a no-op.
 */
@DisplayName("VNPay/MoMo IPN reconciliation on PostgreSQL")
@RequiresPostgres
class GatewayIpnPostgresIT extends AbstractPostgresIT {

    @Autowired private GatewayPaymentReconciler reconciler;
    @Autowired private BookingService bookingService;
    @Autowired private BookingRepository bookingRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private RoomRepository roomRepository;
    @Autowired private RoomTypeRepository roomTypeRepository;

    @MockBean private NotificationProducer notificationProducer;

    @Test
    void momoPaymentConfirmsTheBookingOnceAndAWrongAmountIsKeptForReview() {
        Booking exact = pendingBooking(0);
        String ref = "MOMO-IT-" + System.nanoTime();
        assertThat(reconciler.reconcile(exact.getId(), exact.getTotalPrice(), ref,
                Payment.PaymentGateway.MOMO, Payment.PaymentMethod.QR_CODE))
                .isEqualTo(GatewayPaymentReconciler.Outcome.CONFIRMED);
        assertThat(reconciler.reconcile(exact.getId(), exact.getTotalPrice(), ref,
                Payment.PaymentGateway.MOMO, Payment.PaymentMethod.QR_CODE))
                .isEqualTo(GatewayPaymentReconciler.Outcome.DUPLICATE);
        assertThat(bookingRepository.findById(exact.getId()).orElseThrow().getStatus()).isEqualTo(BookingStatus.PAID);
        assertThat(paymentRepository.findByTransactionRef(ref).orElseThrow().getGateway())
                .isEqualTo(Payment.PaymentGateway.MOMO);

        Booking underpaid = pendingBooking(10);
        String shortRef = "MOMO-IT-SHORT-" + System.nanoTime();
        assertThat(reconciler.reconcile(underpaid.getId(), underpaid.getTotalPrice().subtract(BigDecimal.ONE), shortRef,
                Payment.PaymentGateway.MOMO, Payment.PaymentMethod.QR_CODE))
                .isEqualTo(GatewayPaymentReconciler.Outcome.AMOUNT_MISMATCH);
        Payment kept = paymentRepository.findByTransactionRef(shortRef).orElseThrow();
        assertThat(kept.getReviewRequired()).isTrue();
        assertThat(bookingRepository.findById(underpaid.getId()).orElseThrow().getStatus())
                .isEqualTo(BookingStatus.PENDING_PAYMENT);
    }

    private Booking pendingBooking(int offsetDays) {
        long s = System.nanoTime();
        User u = new User();
        u.setUsername("it_ipn_" + s);
        u.setEmail("it_ipn_" + s + "@it.local");
        u.setPasswordHash("$2a$10$dummy");
        u.setRole(UserRole.USER);
        u.setEmailVerified(true);
        u = userRepository.save(u);

        RoomTypeEntity type = new RoomTypeEntity();
        type.setName("IT ipn type " + s);
        type.setDescription("integration");
        type = roomTypeRepository.save(type);
        Room r = new Room();
        r.setRoomNumber("IT-IPN-" + s);
        r.setRoomType(type);
        r.setPricePerNight(BigDecimal.valueOf(1_000_000));
        r.setCapacity(4);
        r.setBedrooms(2);
        r.setIsAvailable(true);
        r = roomRepository.save(r);

        LocalDate in = LocalDate.now().plusDays(120 + offsetDays);
        return bookingService.createBooking(u, r, in, in.plusDays(2),
                u.getUsername(), "0900000000", u.getEmail(), 2, null, null);
    }
}
