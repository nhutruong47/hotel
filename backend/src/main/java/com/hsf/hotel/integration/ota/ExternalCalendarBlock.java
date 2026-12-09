package com.hsf.hotel.integration.ota;

import com.hsf.hotel.room.model.Room;
import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "external_calendar_blocks", uniqueConstraints = {
        @UniqueConstraint(name = "uq_ext_block_room_uid", columnNames = {"room_id", "external_uid"})
})
public class ExternalCalendarBlock {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "room_id", nullable = false)
    private Room room;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "calendar_id")
    private RoomExternalCalendar calendar;

    @Column(nullable = false, length = 64)
    private String source;

    @Column(name = "external_uid", nullable = false, length = 255)
    private String externalUid;

    @Column(length = 255)
    private String summary;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Column(name = "synced_at", nullable = false)
    private LocalDateTime syncedAt = LocalDateTime.now();

    public ExternalCalendarBlock() {}

    public ExternalCalendarBlock(Room room, RoomExternalCalendar calendar, String source,
                                 String externalUid, String summary, LocalDate startDate, LocalDate endDate) {
        this.room = room;
        this.calendar = calendar;
        this.source = source;
        this.externalUid = externalUid;
        this.summary = summary;
        this.startDate = startDate;
        this.endDate = endDate;
        this.syncedAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public Room getRoom() { return room; }
    public String getSource() { return source; }
    public String getExternalUid() { return externalUid; }
    public String getSummary() { return summary; }
    public LocalDate getStartDate() { return startDate; }
    public LocalDate getEndDate() { return endDate; }
    public LocalDateTime getSyncedAt() { return syncedAt; }

    public void setStartDate(LocalDate startDate) { this.startDate = startDate; }
    public void setEndDate(LocalDate endDate) { this.endDate = endDate; }
    public void setSummary(String summary) { this.summary = summary; }
    public void setSyncedAt(LocalDateTime syncedAt) { this.syncedAt = syncedAt; }
}
