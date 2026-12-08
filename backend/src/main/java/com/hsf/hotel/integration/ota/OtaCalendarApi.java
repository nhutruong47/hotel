package com.hsf.hotel.integration.ota;

import com.hsf.hotel.config.ApiPaths;
import com.hsf.hotel.config.ApiResponse;
import com.hsf.hotel.config.ErrorCodes;
import com.hsf.hotel.exception.ApiException;
import com.hsf.hotel.exception.ForbiddenException;
import com.hsf.hotel.exception.ResourceNotFoundException;
import com.hsf.hotel.integration.common.OutboundUrlGuard;
import com.hsf.hotel.room.model.Room;
import com.hsf.hotel.room.repository.RoomRepository;
import com.hsf.hotel.user.model.User;
import com.hsf.hotel.user.model.UserRole;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@com.hsf.hotel.config.ApiController
@RequestMapping(ApiPaths.V1 + "/ota")
public class OtaCalendarApi {

    public record CreateCalendarRequest(Integer roomId, String channelName, String icalImportUrl) {}

    private final RoomExternalCalendarRepository calendarRepository;
    private final RoomRepository roomRepository;
    private final OtaCalendarSyncService syncService;

    public OtaCalendarApi(RoomExternalCalendarRepository calendarRepository,
                          RoomRepository roomRepository,
                          OtaCalendarSyncService syncService) {
        this.calendarRepository = calendarRepository;
        this.roomRepository = roomRepository;
        this.syncService = syncService;
    }

    /** Public iCal feed for Booking.com / Airbnb / Agoda to import, authenticated by per-channel exportToken. */
    @GetMapping(value = "/rooms/{roomId}/calendar.ics", produces = "text/calendar;charset=UTF-8")
    public ResponseEntity<byte[]> exportIcal(@PathVariable Integer roomId, @RequestParam String token) {
        calendarRepository.findByRoomIdAndExportToken(roomId, token)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHORIZED, "Invalid iCal token"));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/calendar;charset=UTF-8"))
                .body(syncService.exportRoomIcal(roomId).getBytes(StandardCharsets.UTF_8));
    }

    @GetMapping("/calendars")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> listCalendars(HttpSession session) {
        requireManager(session);
        List<Map<String, Object>> list = calendarRepository.findAll().stream().map(OtaCalendarApi::toDto).toList();
        return ResponseEntity.ok(ApiResponse.ok(list));
    }

    @PostMapping("/calendars")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createCalendar(
            @RequestBody CreateCalendarRequest req, HttpSession session) {
        requireManager(session);
        if (req.roomId() == null || req.channelName() == null || req.channelName().isBlank()
                || req.channelName().length() > 64) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCodes.BAD_REQUEST,
                    "Cần roomId và tên kênh (tối đa 64 ký tự)");
        }
        String importUrl = req.icalImportUrl() == null || req.icalImportUrl().isBlank()
                ? null
                : OutboundUrlGuard.requirePublicHttps(req.icalImportUrl()).toString();
        Room room = roomRepository.findById(req.roomId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy villa #" + req.roomId()));
        RoomExternalCalendar saved = calendarRepository.save(
                new RoomExternalCalendar(room, req.channelName().trim(), importUrl));
        return ResponseEntity.ok(ApiResponse.ok(toDto(saved)));
    }

    @PostMapping("/calendars/{id}/sync")
    public ResponseEntity<ApiResponse<Map<String, Object>>> triggerSync(
            @PathVariable Long id, HttpSession session) {
        requireManager(session);
        int count = syncService.syncCalendar(id);
        return ResponseEntity.ok(ApiResponse.ok(Map.of("calendarId", id, "syncedEvents", count)));
    }

    private static Map<String, Object> toDto(RoomExternalCalendar c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.getId());
        m.put("roomId", c.getRoom().getId());
        m.put("channelName", c.getChannelName());
        m.put("icalImportUrl", c.getIcalImportUrl());
        m.put("exportUrl", ApiPaths.V1 + "/ota/rooms/" + c.getRoom().getId() + "/calendar.ics?token=" + c.getExportToken());
        m.put("syncStatus", c.getSyncStatus());
        m.put("lastSyncedAt", c.getLastSyncedAt());
        m.put("lastError", c.getLastError());
        return m;
    }

    private static void requireManager(HttpSession session) {
        User u = (User) session.getAttribute("user");
        if (u == null) throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHORIZED, "Vui lòng đăng nhập");
        if (!u.getRoleEnum().includes(UserRole.MANAGER)) throw new ForbiddenException("Yêu cầu quyền Quản lý trở lên");
    }
}
