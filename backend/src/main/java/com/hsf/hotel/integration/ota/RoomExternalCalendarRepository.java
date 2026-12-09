package com.hsf.hotel.integration.ota;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface RoomExternalCalendarRepository extends JpaRepository<RoomExternalCalendar, Long> {
    List<RoomExternalCalendar> findByActiveTrue();
    List<RoomExternalCalendar> findByRoomId(Integer roomId);
    Optional<RoomExternalCalendar> findByRoomIdAndExportToken(Integer roomId, String exportToken);
}
