package com.hsf.hotel.integration.ota;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ExternalCalendarBlockRepository extends JpaRepository<ExternalCalendarBlock, Long> {
    Optional<ExternalCalendarBlock> findByRoomIdAndExternalUid(Integer roomId, String externalUid);
    List<ExternalCalendarBlock> findByRoomId(Integer roomId);
    List<ExternalCalendarBlock> findByCalendarId(Long calendarId);

    @Query("SELECT b FROM ExternalCalendarBlock b WHERE b.room.id = :roomId AND b.startDate < :checkOut AND b.endDate > :checkIn")
    List<ExternalCalendarBlock> findOverlappingBlocks(
            @Param("roomId") Integer roomId,
            @Param("checkIn") LocalDate checkIn,
            @Param("checkOut") LocalDate checkOut);
}
