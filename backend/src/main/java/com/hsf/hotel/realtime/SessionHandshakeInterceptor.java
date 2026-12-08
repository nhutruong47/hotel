package com.hsf.hotel.realtime;

import com.hsf.hotel.user.model.UserRole;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.socket.server.support.DefaultHandshakeHandler;

import java.security.Principal;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Admits a WebSocket upgrade only for a signed-in HTTP session. Runs inside the
 * Spring Security filter chain, so the {@code SecurityContext} built by
 * {@code SessionAuthBridgeFilter} (fresh from the database on every request) is
 * available. The resulting {@link RealtimePrincipal} and the HTTP session id are
 * stored on the socket so the session can be closed when the HTTP session ends.
 *
 * <p>Cross-site WebSocket hijacking is blocked separately by the Origin allowlist
 * on the endpoint (browsers always send Origin on WebSocket handshakes).
 */
public class SessionHandshakeInterceptor implements HandshakeInterceptor {

    static final String PRINCIPAL_ATTR = "realtime.principal";
    static final String HTTP_SESSION_ATTR = "realtime.httpSessionId";

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
        RealtimePrincipal principal = toPrincipal(SecurityContextHolder.getContext().getAuthentication());
        HttpSession httpSession = request instanceof ServletServerHttpRequest servlet
                ? servlet.getServletRequest().getSession(false)
                : null;
        if (principal == null || httpSession == null) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        attributes.put(PRINCIPAL_ATTR, principal);
        attributes.put(HTTP_SESSION_ATTR, httpSession.getId());
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception) {
        // nothing to do
    }

    /** Package-private for tests. The bridge stores the user id in the authentication details. */
    static RealtimePrincipal toPrincipal(Authentication auth) {
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken
                || !(auth.getDetails() instanceof Integer userId)) {
            return null;
        }
        Set<String> authorities = auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());
        UserRole role = UserRole.USER;
        for (UserRole candidate : UserRole.values()) {
            if (authorities.contains("ROLE_" + candidate.name()) && candidate.includes(role)) {
                role = candidate;
            }
        }
        return new RealtimePrincipal(userId, auth.getName(), role);
    }

    /** Uses the principal resolved by {@link SessionHandshakeInterceptor} as the socket's user. */
    static class PrincipalHandshakeHandler extends DefaultHandshakeHandler {
        @Override
        protected Principal determineUser(ServerHttpRequest request, WebSocketHandler wsHandler,
                                          Map<String, Object> attributes) {
            return (Principal) attributes.get(PRINCIPAL_ATTR);
        }
    }
}
