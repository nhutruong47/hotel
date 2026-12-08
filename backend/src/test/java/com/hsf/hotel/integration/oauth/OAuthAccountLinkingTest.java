package com.hsf.hotel.integration.oauth;

import com.hsf.hotel.admin.service.AuditLogService;
import com.hsf.hotel.exception.ApiException;
import com.hsf.hotel.user.model.User;
import com.hsf.hotel.user.model.UserRole;
import com.hsf.hotel.user.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** ADR-0013 account-linking rules for Google/Apple sign-in. */
class OAuthAccountLinkingTest {

    private static final OAuthTokenVerifierService.VerifiedOAuthUser GOOGLE_USER =
            new OAuthTokenVerifierService.VerifiedOAuthUser("GOOGLE", "sub-1", "Guest@Example.com", "Guest");

    private UserOAuthIdentityRepository identities;
    private UserRepository users;
    private PasswordEncoder encoder;
    private OAuthTokenVerifierService verifier;
    private OAuthAuthApi api;
    private final HttpServletRequest request = mock(HttpServletRequest.class);

    @BeforeEach
    void setUp() {
        identities = mock(UserOAuthIdentityRepository.class);
        users = mock(UserRepository.class);
        encoder = mock(PasswordEncoder.class);
        when(encoder.encode(anyString())).thenReturn("{bcrypt}random");
        when(users.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(identities.findByProviderAndProviderUserId(any(), any())).thenReturn(Optional.empty());
        verifier = mock(OAuthTokenVerifierService.class);
        api = new OAuthAuthApi(verifier, identities, users, encoder,
                mock(AuditLogService.class), new OAuthNonceStore());
    }

    private static User user(UserRole role, boolean verified, boolean disabled) {
        User u = new User();
        u.setId(7);
        u.setUsername("existing");
        u.setEmail("guest@example.com");
        u.setPassword("{bcrypt}known-by-registrant");
        u.setRole(role);
        u.setEmailVerified(verified);
        u.setDisabled(disabled);
        return u;
    }

    private static void assertStatus(Runnable call, HttpStatus status) {
        assertThatThrownBy(call::run).isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getStatus()).isEqualTo(status));
    }

    @Test
    void staffAccountsAreNeverLinkedByEmail() {
        for (UserRole role : new UserRole[]{UserRole.STAFF, UserRole.MANAGER, UserRole.ADMIN}) {
            when(users.findByEmailIgnoreCase("guest@example.com")).thenReturn(Optional.of(user(role, true, false)));
            assertStatus(() -> api.resolveOrCreateUser(GOOGLE_USER, request), HttpStatus.CONFLICT);
        }
        verify(identities, never()).save(any());
    }

    @Test
    void disabledAccountsAreRefused() {
        when(users.findByEmailIgnoreCase("guest@example.com")).thenReturn(Optional.of(user(UserRole.USER, true, true)));
        assertStatus(() -> api.resolveOrCreateUser(GOOGLE_USER, request), HttpStatus.FORBIDDEN);

        UserOAuthIdentity linked = new UserOAuthIdentity(user(UserRole.USER, true, true), "GOOGLE", "sub-1", "guest@example.com");
        when(identities.findByProviderAndProviderUserId("GOOGLE", "sub-1")).thenReturn(Optional.of(linked));
        assertStatus(() -> api.resolveOrCreateUser(GOOGLE_USER, request), HttpStatus.FORBIDDEN);
    }

    @Test
    void verifiedGuestAccountIsLinkedAndKeepsItsPassword() {
        User existing = user(UserRole.USER, true, false);
        when(users.findByEmailIgnoreCase("guest@example.com")).thenReturn(Optional.of(existing));

        User resolved = api.resolveOrCreateUser(GOOGLE_USER, request);

        assertThat(resolved).isSameAs(existing);
        assertThat(resolved.getPassword()).isEqualTo("{bcrypt}known-by-registrant");
        verify(identities).save(any(UserOAuthIdentity.class));
    }

    @Test
    void unverifiedGuestAccountLosesThePasswordNobodyProvedOwnershipOf() {
        User squatted = user(UserRole.USER, false, false);
        when(users.findByEmailIgnoreCase("guest@example.com")).thenReturn(Optional.of(squatted));

        User resolved = api.resolveOrCreateUser(GOOGLE_USER, request);

        assertThat(resolved.getEmailVerified()).isTrue();
        assertThat(resolved.getPassword()).isEqualTo("{bcrypt}random");
    }

    @Test
    void newEmailCreatesAVerifiedGuest() {
        when(users.findByEmailIgnoreCase("guest@example.com")).thenReturn(Optional.empty());
        when(users.findByUsername(anyString())).thenReturn(Optional.empty());

        User created = api.resolveOrCreateUser(GOOGLE_USER, request);

        assertThat(created.getRoleEnum()).isEqualTo(UserRole.USER);
        assertThat(created.getEmail()).isEqualTo("guest@example.com");
        assertThat(created.getEmailVerified()).isTrue();
        ArgumentCaptor<UserOAuthIdentity> link = ArgumentCaptor.forClass(UserOAuthIdentity.class);
        verify(identities).save(link.capture());
    }

    @Test
    void providersEndpointPublishesWhatTheSignInButtonNeeds() {
        when(verifier.isGoogleConfigured()).thenReturn(true);
        when(verifier.googleClientId()).thenReturn("web.apps.googleusercontent.com");
        when(verifier.isAppleConfigured()).thenReturn(true);
        when(verifier.appleClientId()).thenReturn("com.nhuvillas.web");

        Map<String, Object> providers = api.getEnabledProviders().getBody().getData();

        assertThat(providers)
                .containsEntry("google", true)
                .containsEntry("apple", true)
                .containsEntry("googleClientId", "web.apps.googleusercontent.com")
                .containsEntry("appleClientId", "com.nhuvillas.web");
    }

    @Test
    void providersEndpointHidesGoogleWhenItIsOff() {
        Map<String, Object> providers = api.getEnabledProviders().getBody().getData();

        assertThat(providers).containsEntry("google", false).containsEntry("googleClientId", null)
                .containsEntry("apple", false).containsEntry("appleClientId", null);
    }

    /** Runs Apple sign-in up to token verification and returns the nonce check it was given. */
    private Predicate<String> appleNonceCheckFor(MockHttpServletRequest browser) {
        AtomicReference<Predicate<String>> check = new AtomicReference<>();
        doAnswer(inv -> {
            check.set(inv.getArgument(2));
            throw new ApiException(HttpStatus.UNAUTHORIZED, "STOP", "stop before sign-in");
        }).when(verifier).verifyAppleIdToken(anyString(), any(), any());
        OAuthAuthApi.OAuthLoginRequest body = new OAuthAuthApi.OAuthLoginRequest();
        body.idToken = "apple-id-token";
        assertThatThrownBy(() -> api.loginWithApple(body, browser, new MockHttpServletResponse()))
                .isInstanceOf(ApiException.class);
        return check.get();
    }

    @Test
    void appleSignInOnlyAcceptsANonceIssuedToTheSameBrowserSessionOnce() {
        when(verifier.isAppleConfigured()).thenReturn(true);
        MockHttpServletRequest browser = new MockHttpServletRequest();
        var issued = api.issueNonce(browser);
        String nonce = (String) issued.getBody().getData().get("nonce");
        assertThat(nonce).hasSizeGreaterThanOrEqualTo(43);
        assertThat(issued.getHeaders().getCacheControl()).contains("no-store");

        MockHttpServletRequest otherBrowser = new MockHttpServletRequest();
        api.issueNonce(otherBrowser);
        assertThat(appleNonceCheckFor(otherBrowser).test(nonce)).isFalse();
        assertThat(appleNonceCheckFor(new MockHttpServletRequest()).test(nonce)).isFalse();

        MockHttpServletRequest sameBrowser = new MockHttpServletRequest();
        sameBrowser.setSession(browser.getSession(false));
        assertThat(appleNonceCheckFor(sameBrowser).test(nonce)).isTrue();
        assertThat(appleNonceCheckFor(sameBrowser).test(nonce)).as("one-time").isFalse();
    }

    @Test
    void nonceEndpointIsUnavailableWhileAppleIsOff() {
        MockHttpServletRequest browser = new MockHttpServletRequest();
        assertStatus(() -> api.issueNonce(browser), HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(browser.getSession(false)).as("no session for nothing").isNull();
    }
}
