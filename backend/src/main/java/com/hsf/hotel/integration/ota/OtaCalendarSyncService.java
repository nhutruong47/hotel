package com.hsf.hotel.integration.ota;

import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.booking.model.BookingStatus;
import com.hsf.hotel.booking.repository.BookingRepository;
import com.hsf.hotel.booking.service.ExternalOccupancyCheck;
import com.hsf.hotel.integration.common.OutboundUrlGuard;
import com.hsf.hotel.integration.common.ExternalApiAuditService;
import com.hsf.hotel.room.model.Room;
import com.hsf.hotel.room.repository.RoomRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.reactive.function.client.ExchangeStrategies;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 2-way OTA iCal (RFC 5545) synchronization service for Booking.com, Airbnb, Agoda, Traveloka.
 *
 * <p>Imported reservations become {@link ExternalCalendarBlock}s that the booking
 * engine treats as occupied ({@link ExternalOccupancyCheck}). Each successful import
 * replaces the calendar's previous blocks, so a reservation cancelled on the OTA
 * frees the dates again. Import URLs are fetched only after {@link OutboundUrlGuard}
 * (ADR-0013).</p>
 */
@Service
public class OtaCalendarSyncService implements ExternalOccupancyCheck {

    /** UID prefix of the events we export ourselves; an OTA echoing them back is ignored. */
    static final String OWN_UID_PREFIX = "nhuvillas-booking-";
    private static final int MAX_ICAL_BYTES = 2 * 1024 * 1024;

    private static final Logger log = LoggerFactory.getLogger(OtaCalendarSyncService.class);
    private static final DateTimeFormatter ICS_DATE = DateTimeFormatter.BASIC_ISO_DATE;

    private final RoomExternalCalendarRepository calendarRepository;
    private final ExternalCalendarBlockRepository blockRepository;
    private final BookingRepository bookingRepository;
    private final RoomRepository roomRepository;
    private final ExternalApiAuditService auditService;
    private final WebClient webClient;

    public OtaCalendarSyncService(RoomExternalCalendarRepository calendarRepository,
                                  ExternalCalendarBlockRepository blockRepository,
                                  BookingRepository bookingRepository,
                                  RoomRepository roomRepository,
                                  ExternalApiAuditService auditService) {
        this.calendarRepository = calendarRepository;
        this.blockRepository = blockRepository;
        this.bookingRepository = bookingRepository;
        this.roomRepository = roomRepository;
        this.auditService = auditService;
        this.webClient = WebClient.builder()
                .exchangeStrategies(ExchangeStrategies.builder()
                        .codecs(c -> c.defaultCodecs().maxInMemorySize(MAX_ICAL_BYTES))
                        .build())
                .build();
    }

    @Override
    public boolean isOccupied(Integer roomId, LocalDate checkIn, LocalDate exclusiveEnd) {
        return roomId != null && hasExternalBlockConflict(roomId, checkIn, exclusiveEnd);
    }

    @Transactional(readOnly = true)
    public String exportRoomIcal(Integer roomId) {
        Room room = roomRepository.findById(roomId).orElse(null);
        List<Booking> bookings = bookingRepository.findByRoomId(roomId);

        StringBuilder sb = new StringBuilder();
        sb.append("BEGIN:VCALENDAR\r\n");
        sb.append("VERSION:2.0\r\n");
        sb.append("PRODID:-//Nhu Villas//Direct Booking Channel Sync//EN\r\n");
        sb.append("CALSCALE:GREGORIAN\r\n");
        sb.append("METHOD:PUBLISH\r\n");

        for (Booking b : bookings) {
            if (b.getStatus() == BookingStatus.CANCELLED
                    || b.getStatus() == BookingStatus.EXPIRED
                    || b.getStatus() == BookingStatus.NO_SHOW) {
                continue;
            }
            if (b.getCheckInDate() == null || b.getCheckOutDate() == null) continue;
            sb.append("BEGIN:VEVENT\r\n");
            sb.append("UID:").append(OWN_UID_PREFIX).append(b.getId()).append("@nhu-villas.com\r\n");
            sb.append("DTSTART;VALUE=DATE:").append(b.getCheckInDate().format(ICS_DATE)).append("\r\n");
            sb.append("DTEND;VALUE=DATE:").append(b.getCheckOutDate().format(ICS_DATE)).append("\r\n");
            sb.append("SUMMARY:Reserved - ").append(room != null ? room.getRoomNumber() : "Villa").append("\r\n");
            sb.append("STATUS:CONFIRMED\r\n");
            sb.append("END:VEVENT\r\n");
        }
        sb.append("END:VCALENDAR\r\n");
        return sb.toString();
    }

    @Scheduled(fixedDelayString = "${app.ota.ical-sync-ms:900000}", initialDelayString = "120000")
    public void syncAllActiveCalendars() {
        for (RoomExternalCalendar cal : calendarRepository.findByActiveTrue()) {
            if (cal.getIcalImportUrl() != null && !cal.getIcalImportUrl().isBlank()) {
                try {
                    syncCalendar(cal.getId());
                } catch (Exception e) {
                    log.warn("Scheduled OTA sync failed for calendar #{}: {}", cal.getId(), e.getMessage());
                }
            }
        }
    }

    @Transactional
    public int syncCalendar(Long calendarId) {
        RoomExternalCalendar cal = calendarRepository.findById(calendarId)
                .orElseThrow(() -> new IllegalArgumentException("Calendar not found: " + calendarId));
        if (cal.getIcalImportUrl() == null || cal.getIcalImportUrl().isBlank()) {
            return 0;
        }
        try {
            // Re-checked before every fetch: DNS may have changed since the URL was saved.
            java.net.URI target = OutboundUrlGuard.requirePublicHttps(cal.getIcalImportUrl());
            String ics = webClient.get()
                    .uri(target)
                    .retrieve()
                    .bodyToMono(String.class)
                    .timeout(Duration.ofSeconds(15))
                    .block();

            if (ics == null || !ics.contains("BEGIN:VCALENDAR")) {
                throw new IllegalStateException("Response is not an iCalendar feed");
            }
            int count = importIcalContent(cal, ics);
            cal.setLastSyncedAt(LocalDateTime.now());
            cal.setSyncStatus("OK");
            cal.setLastError(null);
            calendarRepository.save(cal);
            auditService.record("OTA_ICAL", "sync:" + cal.getChannelName(), "INBOUND", "SUCCESS", 200,
                    String.valueOf(cal.getId()), "Synced " + count + " events");
            return count;
        } catch (Exception e) {
            cal.setLastSyncedAt(LocalDateTime.now());
            cal.setSyncStatus("ERROR");
            cal.setLastError(e.getMessage() != null && e.getMessage().length() > 450
                    ? e.getMessage().substring(0, 450) : e.getMessage());
            calendarRepository.save(cal);
            auditService.record("OTA_ICAL", "sync:" + cal.getChannelName(), "INBOUND", "FAILED", null,
                    String.valueOf(cal.getId()), e.getMessage());
            return 0;
        }
    }

    /**
     * Upserts the feed's events as blocks and removes this calendar's blocks that are
     * no longer in the feed. Only call with a complete, successfully fetched feed.
     */
    @Transactional
    public int importIcalContent(RoomExternalCalendar cal, String icsContent) {
        if (icsContent == null || icsContent.isBlank()) return 0;
        Set<String> seenUids = new HashSet<>();
        String[] lines = icsContent.replace("\r\n", "\n").split("\n");
        boolean inEvent = false;
        String uid = null, summary = null;
        LocalDate dtStart = null, dtEnd = null;
        int imported = 0;

        for (String rawLine : lines) {
            String line = rawLine.trim();
            if ("BEGIN:VEVENT".equalsIgnoreCase(line)) {
                inEvent = true;
                uid = null; summary = null; dtStart = null; dtEnd = null;
            } else if ("END:VEVENT".equalsIgnoreCase(line) && inEvent) {
                if (uid != null && dtStart != null && !uid.startsWith(OWN_UID_PREFIX)) {
                    seenUids.add(uid);
                    // DTEND is exclusive (check-out day); a missing or non-positive span blocks one night.
                    LocalDate end = dtEnd != null && dtEnd.isAfter(dtStart) ? dtEnd : dtStart.plusDays(1);
                    String finalUid = uid;
                    String finalSummary = summary != null ? summary : cal.getChannelName() + " Reservation";
                    LocalDate finalStart = dtStart;
                    ExternalCalendarBlock block = blockRepository
                            .findByRoomIdAndExternalUid(cal.getRoom().getId(), finalUid)
                            .orElseGet(() -> new ExternalCalendarBlock(
                                    cal.getRoom(), cal, cal.getChannelName(), finalUid, finalSummary, finalStart, end));
                    block.setStartDate(finalStart);
                    block.setEndDate(end);
                    block.setSummary(finalSummary);
                    block.setSyncedAt(LocalDateTime.now());
                    blockRepository.save(block);
                    imported++;
                }
                inEvent = false;
            } else if (inEvent) {
                if (line.startsWith("UID:")) {
                    uid = line.substring(4).trim();
                } else if (line.startsWith("SUMMARY:")) {
                    summary = line.substring(8).trim();
                } else if (line.startsWith("DTSTART")) {
                    dtStart = parseIcalDate(line);
                } else if (line.startsWith("DTEND")) {
                    dtEnd = parseIcalDate(line);
                }
            }
        }
        if (cal.getId() != null) {
            for (ExternalCalendarBlock stale : blockRepository.findByCalendarId(cal.getId())) {
                if (!seenUids.contains(stale.getExternalUid())) {
                    blockRepository.delete(stale);
                }
            }
        }
        return imported;
    }

    public boolean hasExternalBlockConflict(Integer roomId, LocalDate checkIn, LocalDate checkOut) {
        return !blockRepository.findOverlappingBlocks(roomId, checkIn, checkOut).isEmpty();
    }

    static LocalDate parseIcalDate(String line) {
        int colon = line.indexOf(':');
        if (colon < 0) return null;
        String val = line.substring(colon + 1).trim();
        if (val.length() >= 8) {
            try {
                return LocalDate.parse(val.substring(0, 8), ICS_DATE);
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }
}
