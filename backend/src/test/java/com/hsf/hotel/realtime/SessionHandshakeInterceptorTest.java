package com.hsf.hotel.realtime;

import com.hsf.hotel.user.model.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;

import static org.assertj.core.api.Assertions.assertThat;

class SessionHandshakeInterceptorTest {

    @Test
    void principalCarriesUserIdAndHighestRole() {
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken("boss", null,
                AuthorityUtils.createAuthorityList("ROLE_USER", "ROLE_STAFF", "ROLE_MANAGER", "ROLE_ADMIN"));
        auth.setDetails(42);

        RealtimePrincipal principal = SessionHandshakeInterceptor.toPrincipal(auth);

        assertThat(principal).isNotNull();
        assertThat(principal.getName()).isEqualTo("42");
        assertThat(principal.userId()).isEqualTo(42);
        assertThat(principal.username()).isEqualTo("boss");
        assertThat(principal.role()).isEqualTo(UserRole.ADMIN);
    }

    @Test
    void staffHierarchyResolvesToStaff() {
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken("desk", null,
                AuthorityUtils.createAuthorityList("ROLE_STAFF", "ROLE_USER"));
        auth.setDetails(7);
        assertThat(SessionHandshakeInterceptor.toPrincipal(auth).role()).isEqualTo(UserRole.STAFF);
    }

    @Test
    void anonymousOrUnbridgedAuthenticationIsRejected() {
        assertThat(SessionHandshakeInterceptor.toPrincipal(null)).isNull();
        assertThat(SessionHandshakeInterceptor.toPrincipal(new AnonymousAuthenticationToken(
                "key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")))).isNull();

        // Authenticated, but not by SessionAuthBridgeFilter (no user id in details).
        UsernamePasswordAuthenticationToken noId = new UsernamePasswordAuthenticationToken("x", null,
                AuthorityUtils.createAuthorityList("ROLE_USER"));
        assertThat(SessionHandshakeInterceptor.toPrincipal(noId)).isNull();

        // Not authenticated at all.
        UsernamePasswordAuthenticationToken unauthenticated = new UsernamePasswordAuthenticationToken("x", "pw");
        unauthenticated.setDetails(1);
        assertThat(SessionHandshakeInterceptor.toPrincipal(unauthenticated)).isNull();
    }
}
