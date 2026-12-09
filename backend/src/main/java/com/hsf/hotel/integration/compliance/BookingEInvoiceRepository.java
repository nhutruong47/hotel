package com.hsf.hotel.integration.compliance;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface BookingEInvoiceRepository extends JpaRepository<BookingEInvoice, Long> {
    Optional<BookingEInvoice> findByBookingId(Integer bookingId);
}
