package com.hsf.hotel.booking.event;

import com.hsf.hotel.booking.model.BookingStatus;

import java.time.LocalDateTime;

/**
 * A booking moved through its lifecycle (or was modified in place, in which case
 * {@code fromStatus == toStatus}). Raised once per persisted
 * {@code BookingStatusTransition}, so every code path that records a transition
 * (booking and payment services alike) publishes it.
 *
 * <p>Carries identifiers only: consumers that need more re-read the booking through
 * the normal, authorized API. Listeners that act outside the database must use
 * {@code @TransactionalEventListener(AFTER_COMMIT)} so a rolled-back change is never
 * announced.
 */
public record BookingStatusChangedEvent(
        Integer bookingId,
        Integer guestUserId,
        Integer roomId,
        BookingStatus fromStatus,
        BookingStatus toStatus,
        LocalDateTime occurredAt
) {
}
