package com.hsf.hotel.realtime;

import com.hsf.hotel.user.repository.UserRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.security.web.session.HttpSessionEventPublisher;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;

import java.util.stream.Stream;

/**
 * Realtime push: STOMP over a plain WebSocket at {@value RealtimeDestinations#ENDPOINT}
 * with Spring's in-memory broker (ADR-0012). Server-to-client only.
 *
 * <p>Security model: the handshake needs a signed-in HTTP session (Spring Security
 * already requires authentication for {@code /api/v1/**}; {@link SessionHandshakeInterceptor}
 * fixes the principal), the Origin must be in {@code app.cors.allowed-origins} (same
 * origin is always allowed), subscriptions are authorized per destination
 * ({@link StompAuthorizationInterceptor}) and sockets are closed when the HTTP session
 * ends or the user's access changes ({@link RealtimeSessionRegistry}).
 *
 * <p>The simple broker keeps subscriptions in memory, so all clients must reach the
 * same backend instance. Scaling out means switching to a broker relay (RabbitMQ STOMP
 * plugin); see ADR-0012.
 */
@Configuration
@EnableWebSocketMessageBroker
@ConditionalOnProperty(name = "app.realtime.enabled", havingValue = "true", matchIfMissing = true)
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    /** Server and client heartbeat (ms): keeps proxies from idling the socket out and detects dead peers. */
    static final long HEARTBEAT_MS = 10_000;

    private final String[] allowedOrigins;
    private final UserRepository userRepository;
    private final RealtimeSessionRegistry sessionRegistry;
    private TaskScheduler brokerScheduler;

    public WebSocketConfig(
            @Value("${app.cors.allowed-origins:}") String allowedOrigins,
            UserRepository userRepository,
            ObjectProvider<MeterRegistry> meterRegistry) {
        this.allowedOrigins = Stream.of(allowedOrigins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toArray(String[]::new);
        this.userRepository = userRepository;
        this.sessionRegistry = new RealtimeSessionRegistry(meterRegistry);
    }

    /** The framework's broker scheduler; lazy to avoid a cycle with this configurer. */
    @Autowired
    void setBrokerScheduler(@Lazy @Qualifier("messageBrokerTaskScheduler") TaskScheduler scheduler) {
        this.brokerScheduler = scheduler;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint(RealtimeDestinations.ENDPOINT)
                // Exact origins, like the CORS policy. An empty list still admits same-origin.
                .setAllowedOrigins(allowedOrigins)
                .setHandshakeHandler(new SessionHandshakeInterceptor.PrincipalHandshakeHandler())
                .addInterceptors(new SessionHandshakeInterceptor());
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/queue", "/topic")
                .setHeartbeatValue(new long[]{HEARTBEAT_MS, HEARTBEAT_MS})
                .setTaskScheduler(brokerScheduler);
        // No @MessageMapping handlers: SEND frames are rejected by the interceptor.
        registry.setApplicationDestinationPrefixes("/app");
        registry.setUserDestinationPrefix(RealtimeDestinations.USER_PREFIX);
        registry.setPreservePublishOrder(true);
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new StompAuthorizationInterceptor(userRepository));
    }

    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration registration) {
        registration
                // Clients only send CONNECT/SUBSCRIBE/heartbeats.
                .setMessageSizeLimit(8 * 1024)
                // Drop slow consumers instead of buffering without bound.
                .setSendBufferSizeLimit(256 * 1024)
                .setSendTimeLimit(15_000)
                // A socket that never sends CONNECT is closed.
                .setTimeToFirstMessage(15_000)
                .addDecoratorFactory(sessionRegistry);
    }

    @Bean
    public RealtimeSessionRegistry realtimeSessionRegistry() {
        return sessionRegistry;
    }

    @Bean
    public RealtimeRelay realtimeRelay(SimpMessagingTemplate messagingTemplate) {
        return new RealtimeRelay(messagingTemplate);
    }

    /** Publishes HttpSessionDestroyedEvent (logout, timeout) so open sockets can be closed. */
    @Bean
    public HttpSessionEventPublisher httpSessionEventPublisher() {
        return new HttpSessionEventPublisher();
    }
}
