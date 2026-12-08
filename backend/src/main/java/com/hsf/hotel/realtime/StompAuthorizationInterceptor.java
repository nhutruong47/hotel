package com.hsf.hotel.realtime;

import com.hsf.hotel.security.Authz;
import com.hsf.hotel.user.model.User;
import com.hsf.hotel.user.model.UserRole;
import com.hsf.hotel.user.repository.UserRepository;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;

/**
 * Message-level authorization for inbound STOMP frames (ADR-0012):
 * <ul>
 *   <li>CONNECT needs the principal set at handshake;</li>
 *   <li>SUBSCRIBE is allowed only to the published destinations, and each one is
 *       re-checked against the user's <em>current</em> state in the database
 *       (disabled accounts and demoted staff lose access without waiting for a
 *       reconnect);</li>
 *   <li>SEND is refused: the channel is server-to-client only.</li>
 * </ul>
 * A thrown exception makes the broker answer with an ERROR frame and close the socket.
 */
public class StompAuthorizationInterceptor implements ChannelInterceptor {

    private final UserRepository userRepository;

    public StompAuthorizationInterceptor(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message; // heartbeats and internal messages
        }
        StompCommand command = accessor.getCommand();
        switch (command) {
            case CONNECT, STOMP -> requirePrincipal(accessor);
            case SUBSCRIBE -> authorizeSubscription(requirePrincipal(accessor), accessor.getDestination());
            case SEND -> throw new AccessDeniedException("This channel does not accept client messages");
            default -> {
                // UNSUBSCRIBE, DISCONNECT, ACK/NACK: harmless
            }
        }
        return message;
    }

    private static RealtimePrincipal requirePrincipal(StompHeaderAccessor accessor) {
        if (accessor.getUser() instanceof RealtimePrincipal principal) {
            return principal;
        }
        throw new AccessDeniedException("Authentication required");
    }

    private void authorizeSubscription(RealtimePrincipal principal, String destination) {
        if (destination == null) {
            throw new AccessDeniedException("Missing destination");
        }
        UserRole required;
        if (RealtimeDestinations.USER_SUBSCRIPTIONS.contains(destination)) {
            required = UserRole.USER;
        } else if (RealtimeDestinations.STAFF_SUBSCRIPTIONS.contains(destination)) {
            required = UserRole.STAFF;
        } else {
            throw new AccessDeniedException("Unknown destination");
        }
        User current = userRepository.findById(principal.userId()).orElse(null);
        if (current == null
                || Boolean.TRUE.equals(current.getDisabled())
                || !Boolean.TRUE.equals(current.getEmailVerified())
                || !Authz.atLeast(current, required)) {
            throw new AccessDeniedException("Not allowed to subscribe to " + destination);
        }
    }
}
