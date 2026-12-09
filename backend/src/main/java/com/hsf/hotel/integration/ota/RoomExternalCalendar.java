package com.hsf.hotel.integration.ota;

import com.hsf.hotel.room.model.Room;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "room_external_calendars")
public class RoomExternalCalendar {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "room_id", nullable = false)
    private Room room;

    @Column(name = "channel_name", nullable = false, length = 64)
    private String channelName;

    @Column(name = "ical_import_url", length = 1024)
    private String icalImportUrl;

    @Column(name = "export_token", nullable = false, unique = true, length = 128)
    private String exportToken = UUID.randomUUID().toString().replace("-", "");

    @Column(nullable = false)
    private Boolean active = true;

    @Column(name = "last_synced_at")
    private LocalDateTime lastSyncedAt;

    @Column(name = "sync_status", nullable = false, length = 32)
    private String syncStatus = "IDLE";

    @Column(name = "last_error", length = 500)
    private String lastError;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public RoomExternalCalendar() {}

    public RoomExternalCalendar(Room room, String channelName, String icalImportUrl) {
        this.room = room;
        this.channelName = channelName;
        this.icalImportUrl = icalImportUrl;
    }

    public Long getId() { return id; }
    public Room getRoom() { return room; }
    public String getChannelName() { return channelName; }
    public String getIcalImportUrl() { return icalImportUrl; }
    public String getExportToken() { return exportToken; }
    public Boolean getActive() { return active; }
    public LocalDateTime getLastSyncedAt() { return lastSyncedAt; }
    public String getSyncStatus() { return syncStatus; }
    public String getLastError() { return lastError; }
    public LocalDateTime getCreatedAt() { return createdAt; }

    public void setLastSyncedAt(LocalDateTime t) { this.lastSyncedAt = t; }
    public void setSyncStatus(String s) { this.syncStatus = s; }
    public void setLastError(String e) { this.lastError = e; }
    public void setActive(Boolean active) { this.active = active; }
}
