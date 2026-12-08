package com.hsf.hotel.integration.smartlock;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface BookingAccessCodeRepository extends JpaRepository<BookingAccessCode, Long> {
    Optional<BookingAccessCode> findTopByBookingIdOrderByCreatedAtDesc(Integer bookingId);
    List<BookingAccessCode> findByBookingIdAndStatus(Integer bookingId, String status);
}
