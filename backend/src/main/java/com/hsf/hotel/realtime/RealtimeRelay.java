package com.hsf.hotel.realtime;

import com.hsf.hotel.booking.event.BookingStatusChangedEvent;
import com.hsf.hotel.notification.event.NotificationCreatedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.LocalDateTime;

/**
 * Relays committed domain events to STOMP destinations (ADR-0012).
 *
 * <ul>
 *   <li>Runs after commit only: a rolled-back change is never announced.
 *       {@code fallbackExecution} covers publishers that run without a transaction.</li>
 *   <li>Best effort: realtime is a hint to refresh, never the source of truth, and a
 *       push failure must not surface as an error on a request whose data is already
 *       committed. Clients refetch through the authorized REST API.</li>
 *   <li>Payloads carry identifiers and statuses only, no personal or payment data.</li>
 * </ul>
 */
public class RealtimeRelay {

    private static final Logger log = LoggerFactory.getLogger(RealtimeRelay.class);

    private final SimpMessagingTemplate messaging;

    public RealtimeRelay(SimpMessagingTemplate messaging) {
        this.messaging = messaging;
    }

    /** Wire shape of a booking lifecycle change. */
    public record BookingStatusMessage(Integer bookingId, Integer roomId, String fromStatus,
                                       String toStatus, LocalDateTime occurredAt) {
        static BookingStatusMessage from(BookingStatusChangedEvent event) {
            return new BookingStatusMessage(event.bookingId(), event.roomId(),
                    event.fromStatus() != null ? event.fromStatus().name() : null,
                    event.toStatus().name(), event.occurredAt());
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onNotificationCreated(NotificationCreatedEvent event) {
        if (event.userId() == null) {
            return;
        }
        sendToUser(event.userId(), RealtimeDestinations.NOTIFICATIONS, event.notification());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onBookingStatusChanged(BookingStatusChangedEvent event) {
        BookingStatusMessage message = BookingStatusMessage.from(event);
        if (event.guestUserId() != null) {
            sendToUser(event.guestUserId(), RealtimeDestinations.BOOKINGS, message);
        }
        try {
            messaging.convertAndSend(RealtimeDestinations.STAFF_BOOKINGS, message);
        } catch (RuntimeException ex) {
            log.warn("Realtime push to {} failed: {}", RealtimeDestinations.STAFF_BOOKINGS, ex.getMessage());
        }
    }

    private void sendToUser(Integer userId, String destination, Object payload) {
        try {
            messaging.convertAndSendToUser(String.valueOf(userId), destination, payload);
        } catch (RuntimeException ex) {
            log.warn("Realtime push to user {} {} failed: {}", userId, destination, ex.getMessage());
        }
    }
}
