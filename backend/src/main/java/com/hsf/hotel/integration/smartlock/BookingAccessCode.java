package com.hsf.hotel.integration.smartlock;

import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.room.model.Room;
import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "booking_access_codes")
public class BookingAccessCode {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "booking_id", nullable = false)
    private Booking booking;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "room_id", nullable = false)
    private Room room;

    @Column(nullable = false, length = 32)
    private String provider;

    @Column(name = "external_code_id", length = 128)
    private String externalCodeId;

    @Column(name = "pin_code", nullable = false, length = 32)
    private String pinCode;

    @Column(name = "valid_from", nullable = false)
    private LocalDateTime validFrom;

    @Column(name = "valid_to", nullable = false)
    private LocalDateTime validTo;

    @Column(nullable = false, length = 32)
    private String status = "ACTIVE";

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    public BookingAccessCode() {}

    public BookingAccessCode(Booking booking, Room room, String provider, String externalCodeId,
                             String pinCode, LocalDateTime validFrom, LocalDateTime validTo) {
        this.booking = booking;
        this.room = room;
        this.provider = provider;
        this.externalCodeId = externalCodeId;
        this.pinCode = pinCode;
        this.validFrom = validFrom;
        this.validTo = validTo;
        this.status = "ACTIVE";
    }

    public Long getId() { return id; }
    public Booking getBooking() { return booking; }
    public Room getRoom() { return room; }
    public String getProvider() { return provider; }
    public String getExternalCodeId() { return externalCodeId; }
    public String getPinCode() { return pinCode; }
    public LocalDateTime getValidFrom() { return validFrom; }
    public LocalDateTime getValidTo() { return validTo; }
    public String getStatus() { return status; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getRevokedAt() { return revokedAt; }

    public void markRevoked() {
        this.status = "REVOKED";
        this.revokedAt = LocalDateTime.now();
    }
}
