package com.hsf.hotel.booking.model;
import com.hsf.hotel.user.model.User;
import com.hsf.hotel.booking.model.BookingStatus;
import com.hsf.hotel.booking.model.Booking;

import com.hsf.hotel.booking.event.BookingStatusChangedEvent;
import jakarta.persistence.*;
import org.springframework.data.domain.DomainEvents;

import java.time.LocalDateTime;
import java.util.List;

@Entity
@Table(name = "booking_status_transitions", indexes = {
        @Index(name = "idx_bst_booking", columnList = "booking_id"),
        @Index(name = "idx_bst_booking_created", columnList = "booking_id, created_at"),
        @Index(name = "idx_bst_user", columnList = "user_id"),
        @Index(name = "idx_bst_to_status", columnList = "to_status")
})
public class BookingStatusTransition {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "booking_id", nullable = false)
    private Booking booking;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status")
    private BookingStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false)
    private BookingStatus toStatus;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    @Column(length = 500)
    private String reason;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public BookingStatusTransition() {}

    public BookingStatusTransition(Booking booking, BookingStatus fromStatus, BookingStatus toStatus, User user, String reason) {
        this.booking = booking;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.user = user;
        this.reason = reason;
        this.createdAt = LocalDateTime.now();
    }

    /**
     * Published by Spring Data when this transition is saved through its repository,
     * which every booking and payment code path does; the realtime layer relays it
     * after commit (ADR-0012). Identifiers only, captured while the session is open.
     */
    @DomainEvents
    public List<BookingStatusChangedEvent> domainEvents() {
        if (booking == null || booking.getId() == null || toStatus == null) {
            return List.of();
        }
        Integer guestUserId = booking.getUser() != null ? booking.getUser().getId() : null;
        Integer roomId = booking.getRoom() != null ? booking.getRoom().getId() : null;
        return List.of(new BookingStatusChangedEvent(
                booking.getId(), guestUserId, roomId, fromStatus, toStatus, createdAt));
    }

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public Booking getBooking() {
        return booking;
    }

    public void setBooking(Booking booking) {
        this.booking = booking;
    }

    public BookingStatus getFromStatus() {
        return fromStatus;
    }

    public void setFromStatus(BookingStatus fromStatus) {
        this.fromStatus = fromStatus;
    }

    public BookingStatus getToStatus() {
        return toStatus;
    }

    public void setToStatus(BookingStatus toStatus) {
        this.toStatus = toStatus;
    }

    public User getUser() {
        return user;
    }

    public void setUser(User user) {
        this.user = user;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
