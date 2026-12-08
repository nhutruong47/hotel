package com.hsf.hotel.realtime;

import com.hsf.hotel.user.model.User;
import com.hsf.hotel.user.model.UserRole;
import com.hsf.hotel.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StompAuthorizationInterceptorTest {

    private final UserRepository userRepository = mock(UserRepository.class);
    private final MessageChannel channel = mock(MessageChannel.class);
    private StompAuthorizationInterceptor interceptor;

    @BeforeEach
    void setUp() {
        interceptor = new StompAuthorizationInterceptor(userRepository);
    }

    @Test
    void connectRequiresTheHandshakePrincipal() {
        assertThatThrownBy(() -> interceptor.preSend(frame(StompCommand.CONNECT, null, null), channel))
                .isInstanceOf(AccessDeniedException.class);

        Message<?> ok = frame(StompCommand.CONNECT, principal(1, UserRole.USER), null);
        assertThat(interceptor.preSend(ok, channel)).isSameAs(ok);
    }

    @Test
    void guestMaySubscribeToTheirOwnQueues() {
        stubUser(1, UserRole.USER, false, true);
        for (String destination : RealtimeDestinations.USER_SUBSCRIPTIONS) {
            Message<?> msg = frame(StompCommand.SUBSCRIBE, principal(1, UserRole.USER), destination);
            assertThat(interceptor.preSend(msg, channel)).isSameAs(msg);
        }
    }

    @Test
    void guestMayNotSubscribeToTheStaffFeed() {
        stubUser(1, UserRole.USER, false, true);
        assertThatThrownBy(() -> interceptor.preSend(
                frame(StompCommand.SUBSCRIBE, principal(1, UserRole.USER), RealtimeDestinations.STAFF_BOOKINGS), channel))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void staffMaySubscribeToTheStaffFeed() {
        stubUser(2, UserRole.STAFF, false, true);
        Message<?> msg = frame(StompCommand.SUBSCRIBE, principal(2, UserRole.STAFF), RealtimeDestinations.STAFF_BOOKINGS);
        assertThat(interceptor.preSend(msg, channel)).isSameAs(msg);
    }

    @Test
    void roleIsRecheckedInTheDatabaseNotTrustedFromTheHandshake() {
        // Connected as STAFF, demoted to USER since: the staff feed is refused.
        stubUser(2, UserRole.USER, false, true);
        assertThatThrownBy(() -> interceptor.preSend(
                frame(StompCommand.SUBSCRIBE, principal(2, UserRole.STAFF), RealtimeDestinations.STAFF_BOOKINGS), channel))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void disabledOrUnverifiedOrDeletedUsersCannotSubscribe() {
        stubUser(3, UserRole.ADMIN, true, true);
        assertThatThrownBy(() -> interceptor.preSend(
                frame(StompCommand.SUBSCRIBE, principal(3, UserRole.ADMIN), RealtimeDestinations.USER_NOTIFICATIONS), channel))
                .isInstanceOf(AccessDeniedException.class);

        stubUser(4, UserRole.USER, false, false);
        assertThatThrownBy(() -> interceptor.preSend(
                frame(StompCommand.SUBSCRIBE, principal(4, UserRole.USER), RealtimeDestinations.USER_NOTIFICATIONS), channel))
                .isInstanceOf(AccessDeniedException.class);

        when(userRepository.findById(5)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> interceptor.preSend(
                frame(StompCommand.SUBSCRIBE, principal(5, UserRole.USER), RealtimeDestinations.USER_NOTIFICATIONS), channel))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void unknownAndResolvedDestinationsAreRefusedWithoutADatabaseLookup() {
        for (String destination : new String[]{
                "/topic/anything", "/queue/notifications", "/queue/notifications-userabc123",
                "/user/7/queue/notifications", "/topic/staff/bookings/extra", null}) {
            assertThatThrownBy(() -> interceptor.preSend(
                    frame(StompCommand.SUBSCRIBE, principal(1, UserRole.ADMIN), destination), channel))
                    .as(String.valueOf(destination))
                    .isInstanceOf(AccessDeniedException.class);
        }
        verify(userRepository, never()).findById(any());
    }

    @Test
    void clientsCannotSendMessages() {
        assertThatThrownBy(() -> interceptor.preSend(
                frame(StompCommand.SEND, principal(1, UserRole.ADMIN), "/app/anything"), channel))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> interceptor.preSend(
                frame(StompCommand.SEND, principal(1, UserRole.ADMIN), RealtimeDestinations.STAFF_BOOKINGS), channel))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void disconnectAndUnsubscribePassThrough() {
        Message<?> disconnect = frame(StompCommand.DISCONNECT, principal(1, UserRole.USER), null);
        assertThat(interceptor.preSend(disconnect, channel)).isSameAs(disconnect);
        Message<?> unsubscribe = frame(StompCommand.UNSUBSCRIBE, principal(1, UserRole.USER), null);
        assertThat(interceptor.preSend(unsubscribe, channel)).isSameAs(unsubscribe);
    }

    private void stubUser(int id, UserRole role, boolean disabled, boolean verified) {
        User user = new User();
        user.setId(id);
        user.setUsername("u" + id);
        user.setRole(role);
        user.setDisabled(disabled);
        user.setEmailVerified(verified);
        when(userRepository.findById(id)).thenReturn(Optional.of(user));
    }

    private static RealtimePrincipal principal(int id, UserRole role) {
        return new RealtimePrincipal(id, "u" + id, role);
    }

    private static Message<byte[]> frame(StompCommand command, RealtimePrincipal user, String destination) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        accessor.setSessionId("s1");
        if (user != null) {
            accessor.setUser(user);
        }
        if (destination != null) {
            accessor.setDestination(destination);
        }
        if (command == StompCommand.SUBSCRIBE || command == StompCommand.UNSUBSCRIBE) {
            accessor.setSubscriptionId("sub-0");
        }
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }
}
