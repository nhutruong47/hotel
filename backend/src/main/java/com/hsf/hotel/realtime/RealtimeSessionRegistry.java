package com.hsf.hotel.realtime;

import com.hsf.hotel.user.event.UserAccessChangedEvent;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.event.EventListener;
import org.springframework.security.web.session.HttpSessionDestroyedEvent;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import org.springframework.web.socket.handler.WebSocketHandlerDecoratorFactory;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Tracks open realtime sockets so they can be revoked: a socket outlives the HTTP
 * request that opened it, so logout, session expiry, account disable and role
 * changes must close it explicitly (the client then reconnects and is
 * re-authenticated, or stops if it is no longer signed in).
 * Also exposes {@code hotel.realtime.sessions} for monitoring.
 */
public class RealtimeSessionRegistry implements WebSocketHandlerDecoratorFactory {

    private static final Logger log = LoggerFactory.getLogger(RealtimeSessionRegistry.class);

    /** 1008: the client must not retry with the same credentials before re-checking its session. */
    static final CloseStatus SESSION_REVOKED = CloseStatus.POLICY_VIOLATION.withReason("session revoked");

    private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();

    public RealtimeSessionRegistry(ObjectProvider<MeterRegistry> meterRegistry) {
        meterRegistry.ifAvailable(registry -> Gauge.builder("hotel.realtime.sessions", sessions, Map::size)
                .description("Open realtime (WebSocket) sessions")
                .register(registry));
    }

    @Override
    public WebSocketHandler decorate(WebSocketHandler handler) {
        return new WebSocketHandlerDecorator(handler) {
            @Override
            public void afterConnectionEstablished(WebSocketSession session) throws Exception {
                sessions.put(session.getId(), session);
                super.afterConnectionEstablished(session);
            }

            @Override
            public void afterConnectionClosed(WebSocketSession session, CloseStatus closeStatus) throws Exception {
                sessions.remove(session.getId());
                super.afterConnectionClosed(session, closeStatus);
            }
        };
    }

    public int activeSessions() {
        return sessions.size();
    }

    /** Logout or HTTP session timeout (requires the {@code HttpSessionEventPublisher} listener). */
    @EventListener
    public void onHttpSessionDestroyed(HttpSessionDestroyedEvent event) {
        String httpSessionId = event.getId();
        int closed = closeWhere(s -> Objects.equals(httpSessionId,
                s.getAttributes().get(SessionHandshakeInterceptor.HTTP_SESSION_ATTR)));
        if (closed > 0) {
            log.debug("Closed {} realtime session(s) of ended HTTP session", closed);
        }
    }

    /** Role change or (dis/en)able: runs after the change is committed so a reconnect sees it. */
    @TransactionalEventListener(fallbackExecution = true)
    public void onUserAccessChanged(UserAccessChangedEvent event) {
        int closed = closeForUser(event.userId());
        if (closed > 0) {
            log.info("Closed {} realtime session(s) of user {} ({})", closed, event.userId(), event.reason());
        }
    }

    public int closeForUser(Integer userId) {
        return closeWhere(ownedBy(userId));
    }

    public int countForUser(Integer userId) {
        return (int) sessions.values().stream().filter(ownedBy(userId)).count();
    }

    private static Predicate<WebSocketSession> ownedBy(Integer userId) {
        return s -> s.getPrincipal() instanceof RealtimePrincipal p && Objects.equals(p.userId(), userId);
    }

    private int closeWhere(Predicate<WebSocketSession> filter) {
        List<WebSocketSession> matching = sessions.values().stream().filter(filter).toList();
        for (WebSocketSession session : matching) {
            try {
                session.close(SESSION_REVOKED);
            } catch (IOException | RuntimeException ex) {
                log.debug("Closing realtime session {} failed: {}", session.getId(), ex.getMessage());
            } finally {
                sessions.remove(session.getId());
            }
        }
        return matching.size();
    }
}
