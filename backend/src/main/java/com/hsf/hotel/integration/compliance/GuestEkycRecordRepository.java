package com.hsf.hotel.integration.compliance;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface GuestEkycRecordRepository extends JpaRepository<GuestEkycRecord, Long> {
    List<GuestEkycRecord> findByBookingIdOrderByVerifiedAtDesc(Integer bookingId);
}
