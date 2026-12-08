package com.hsf.hotel.integration.ota;

import com.hsf.hotel.booking.repository.BookingRepository;
import com.hsf.hotel.integration.common.ExternalApiAuditService;
import com.hsf.hotel.room.model.Room;
import com.hsf.hotel.room.repository.RoomRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** ADR-0013: OTA blocks must track the feed and never re-import our own export. */
class OtaCalendarSyncHardeningTest {

    private RoomExternalCalendarRepository calendars;
    private ExternalCalendarBlockRepository blocks;
    private OtaCalendarSyncService service;
    private RoomExternalCalendar calendar;

    @BeforeEach
    void setUp() {
        calendars = mock(RoomExternalCalendarRepository.class);
        blocks = mock(ExternalCalendarBlockRepository.class);
        service = new OtaCalendarSyncService(calendars, blocks, mock(BookingRepository.class),
                mock(RoomRepository.class), mock(ExternalApiAuditService.class));
        Room room = new Room();
        room.setId(9);
        calendar = new RoomExternalCalendar(room, "AIRBNB", "https://93.184.216.34/cal.ics");
        ReflectionTestUtils.setField(calendar, "id", 5L);
        when(blocks.findByRoomIdAndExternalUid(any(), any())).thenReturn(Optional.empty());
        when(blocks.save(any(ExternalCalendarBlock.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private static final String FEED = """
            BEGIN:VCALENDAR
            BEGIN:VEVENT
            UID:airbnb-001@airbnb.com
            DTSTART;VALUE=DATE:20261224
            DTEND;VALUE=DATE:20261226
            END:VEVENT
            BEGIN:VEVENT
            UID:nhuvillas-booking-77@nhu-villas.com
            DTSTART;VALUE=DATE:20261228
            DTEND;VALUE=DATE:20261230
            END:VEVENT
            END:VCALENDAR
            """;

    @Test
    void cancelledOtaReservationsAreRemovedAndOurOwnEventsAreNotImported() {
        ExternalCalendarBlock cancelled = new ExternalCalendarBlock(calendar.getRoom(), calendar, "AIRBNB",
                "airbnb-cancelled@airbnb.com", "x", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3));
        ExternalCalendarBlock stillThere = new ExternalCalendarBlock(calendar.getRoom(), calendar, "AIRBNB",
                "airbnb-001@airbnb.com", "x", LocalDate.of(2026, 12, 24), LocalDate.of(2026, 12, 26));
        when(blocks.findByCalendarId(5L)).thenReturn(List.of(cancelled, stillThere));

        int imported = service.importIcalContent(calendar, FEED);

        assertThat(imported).isEqualTo(1);
        verify(blocks).delete(cancelled);
        verify(blocks, never()).delete(stillThere);
        verify(blocks, never()).findByRoomIdAndExternalUid(eq(9), startsWith("nhuvillas-booking-"));
    }

    @Test
    void sameDayEventStillBlocksOneNight() {
        service.importIcalContent(calendar, """
                BEGIN:VCALENDAR
                BEGIN:VEVENT
                UID:bcom-1
                DTSTART;VALUE=DATE:20261224
                DTEND;VALUE=DATE:20261224
                END:VEVENT
                END:VCALENDAR
                """);
        verify(blocks).save(argThat(b -> b.getEndDate().equals(LocalDate.of(2026, 12, 25))));
    }

    @Test
    void internalImportUrlIsNeverFetched() {
        RoomExternalCalendar internal = new RoomExternalCalendar(calendar.getRoom(), "EVIL", "https://169.254.169.254/latest");
        ReflectionTestUtils.setField(internal, "id", 6L);
        when(calendars.findById(6L)).thenReturn(Optional.of(internal));

        assertThat(service.syncCalendar(6L)).isZero();
        assertThat(internal.getSyncStatus()).isEqualTo("ERROR");
        assertThat(internal.getLastError()).contains("nội bộ");
        verify(blocks, never()).findByCalendarId(any());
    }

    @Test
    void bookingEngineSeesOtaBlocks() {
        when(blocks.findOverlappingBlocks(9, LocalDate.of(2026, 12, 24), LocalDate.of(2026, 12, 25)))
                .thenReturn(List.of(mock(ExternalCalendarBlock.class)));
        assertThat(service.isOccupied(9, LocalDate.of(2026, 12, 24), LocalDate.of(2026, 12, 25))).isTrue();
        assertThat(service.isOccupied(9, LocalDate.of(2027, 1, 5), LocalDate.of(2027, 1, 6))).isFalse();
    }
}
