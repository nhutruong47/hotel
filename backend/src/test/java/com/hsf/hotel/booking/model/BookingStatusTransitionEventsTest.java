package com.hsf.hotel.booking.model;

import com.hsf.hotel.booking.event.BookingStatusChangedEvent;
import com.hsf.hotel.room.model.Room;
import com.hsf.hotel.user.model.User;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BookingStatusTransitionEventsTest {

    @Test
    void savedTransitionAnnouncesTheStatusChangeWithIdentifiersOnly() {
        User guest = new User();
        guest.setId(11);
        Room room = new Room();
        room.setId(22);
        Booking booking = new Booking();
        booking.setId(33);
        booking.setUser(guest);
        booking.setRoom(room);

        BookingStatusTransition transition = new BookingStatusTransition(
                booking, BookingStatus.PENDING_PAYMENT, BookingStatus.PAID, null, "Payment confirmed: TX");

        List<BookingStatusChangedEvent> events = transition.domainEvents();

        assertThat(events).singleElement().satisfies(e -> {
            assertThat(e.bookingId()).isEqualTo(33);
            assertThat(e.guestUserId()).isEqualTo(11);
            assertThat(e.roomId()).isEqualTo(22);
            assertThat(e.fromStatus()).isEqualTo(BookingStatus.PENDING_PAYMENT);
            assertThat(e.toStatus()).isEqualTo(BookingStatus.PAID);
            assertThat(e.occurredAt()).isEqualTo(transition.getCreatedAt());
        });
    }

    @Test
    void incompleteTransitionAnnouncesNothing() {
        assertThat(new BookingStatusTransition().domainEvents()).isEmpty();
        Booking unsaved = new Booking();
        assertThat(new BookingStatusTransition(unsaved, null, BookingStatus.PENDING_PAYMENT, null, "x")
                .domainEvents()).isEmpty();
    }
}
