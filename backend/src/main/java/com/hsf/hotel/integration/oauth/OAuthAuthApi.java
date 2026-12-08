package com.hsf.hotel.integration.oauth;

import com.hsf.hotel.admin.service.AuditLogService;
import com.hsf.hotel.config.ApiPaths;
import com.hsf.hotel.config.ApiResponse;
import com.hsf.hotel.exception.ApiException;
import com.hsf.hotel.security.AuditActions;
import com.hsf.hotel.user.dto.UserSummaryDTO;
import com.hsf.hotel.user.model.User;
import com.hsf.hotel.user.model.UserRole;
import com.hsf.hotel.user.repository.UserRepository;
import com.hsf.hotel.user.service.EmailNormalizer;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Google / Apple sign-in (ADR-0013). The ID token is verified by
 * {@link OAuthTokenVerifierService}; this class decides which local account it
 * opens and then establishes the same server session as password login.
 *
 * <p>Account-linking rules:</p>
 * <ul>
 *   <li>A known provider identity opens its linked account, unless disabled.</li>
 *   <li>A new identity whose verified email matches a guest (USER) account is linked
 *       to it. If that local account never verified its email, whoever registered it
 *       did not prove ownership, so its password is replaced (pre-hijack guard).</li>
 *   <li>Staff, manager and admin accounts are never linked automatically: they must
 *       sign in with their password.</li>
 *   <li>Disabled accounts are refused.</li>
 * </ul>
 */
@com.hsf.hotel.config.ApiController
@RequestMapping(ApiPaths.V1 + "/auth/oauth")
public class OAuthAuthApi {

    public static class OAuthLoginRequest {
        @NotBlank
        public String idToken;
        public String fullName;
    }

    private static final int USERNAME_BASE_MAX = 40;

    private final OAuthTokenVerifierService verifierService;
    private final UserOAuthIdentityRepository oauthIdentityRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditLogService auditLogService;
    private final ChangeSessionIdAuthenticationStrategy sessionStrategy = new ChangeSessionIdAuthenticationStrategy();

    public OAuthAuthApi(OAuthTokenVerifierService verifierService,
                        UserOAuthIdentityRepository oauthIdentityRepository,
                        UserRepository userRepository,
                        PasswordEncoder passwordEncoder,
                        AuditLogService auditLogService) {
        this.verifierService = verifierService;
        this.oauthIdentityRepository = oauthIdentityRepository;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditLogService = auditLogService;
    }

    /**
     * Which sign-in providers are on, plus the Google client id the frontend needs to
     * render the button. Served at runtime so GOOGLE_OAUTH_CLIENT_ID is the single
     * setting (no frontend rebuild); the id is public, unlike a client secret.
     */
    @GetMapping("/providers")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getEnabledProviders() {
        Map<String, Object> providers = new LinkedHashMap<>();
        providers.put("google", verifierService.isGoogleConfigured());
        providers.put("apple", verifierService.isAppleConfigured());
        providers.put("googleClientId", verifierService.googleClientId());
        return ResponseEntity.ok(ApiResponse.ok(providers));
    }

    @PostMapping("/google")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> loginWithGoogle(
            @Valid @RequestBody OAuthLoginRequest req,
            HttpServletRequest request,
            HttpServletResponse response) {
        return signIn(verifierService.verifyGoogleIdToken(req.idToken), request, response);
    }

    @PostMapping("/apple")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> loginWithApple(
            @Valid @RequestBody OAuthLoginRequest req,
            HttpServletRequest request,
            HttpServletResponse response) {
        return signIn(verifierService.verifyAppleIdToken(req.idToken, req.fullName), request, response);
    }

    private ResponseEntity<ApiResponse<Map<String, Object>>> signIn(
            OAuthTokenVerifierService.VerifiedOAuthUser verified,
            HttpServletRequest request,
            HttpServletResponse response) {
        User user = resolveOrCreateUser(verified, request);
        establishSession(user, request, response);
        auditLogService.log(user, AuditActions.LOGIN_SUCCESS, "User", user.getId(),
                "oauth=" + verified.provider() + " username=" + user.getUsername(), request);
        return ResponseEntity.ok(ApiResponse.ok(UserSummaryDTO.from(user).asMap()));
    }

    User resolveOrCreateUser(OAuthTokenVerifierService.VerifiedOAuthUser verified, HttpServletRequest request) {
        Optional<UserOAuthIdentity> existing = oauthIdentityRepository
                .findByProviderAndProviderUserId(verified.provider(), verified.subject());
        if (existing.isPresent()) {
            User linked = existing.get().getUser();
            requireActive(linked);
            return linked;
        }

        String normalizedEmail = EmailNormalizer.normalize(verified.email());
        Optional<User> byEmail = userRepository.findByEmailIgnoreCase(normalizedEmail);
        User user;
        if (byEmail.isPresent()) {
            user = byEmail.get();
            requireActive(user);
            if (user.getRoleEnum() != UserRole.USER) {
                auditLogService.log(user, AuditActions.LOGIN_FAILED, "User", user.getId(),
                        "oauth=" + verified.provider() + " refused: staff accounts are not auto-linked", request);
                throw new ApiException(HttpStatus.CONFLICT, "OAUTH_LINK_NOT_ALLOWED",
                        "Tài khoản nhân viên phải đăng nhập bằng tên đăng nhập và mật khẩu");
            }
            if (!Boolean.TRUE.equals(user.getEmailVerified())) {
                // Whoever registered this account never proved they own the mailbox; the
                // provider just did. Drop the unproven password so it cannot be used later.
                user.setPassword(passwordEncoder.encode(UUID.randomUUID().toString()));
                user.setEmailVerified(true);
                user.setVerificationToken(null);
                user.setTokenExpiry(null);
                user = userRepository.save(user);
                auditLogService.log(user, AuditActions.LOGIN_SUCCESS, "User", user.getId(),
                        "oauth=" + verified.provider() + " claimed unverified account; password reset", request);
            }
        } else {
            user = userRepository.save(newGuest(verified, normalizedEmail));
        }
        oauthIdentityRepository.save(new UserOAuthIdentity(user, verified.provider(), verified.subject(), normalizedEmail));
        return user;
    }

    private User newGuest(OAuthTokenVerifierService.VerifiedOAuthUser verified, String normalizedEmail) {
        String base = normalizedEmail.substring(0, Math.max(0, normalizedEmail.indexOf('@')))
                .replaceAll("[^a-zA-Z0-9._-]", "");
        if (base.length() > USERNAME_BASE_MAX) base = base.substring(0, USERNAME_BASE_MAX);
        if (base.length() < 3) base = "guest";
        String candidate = base;
        int suffix = 1;
        while (userRepository.findByUsername(candidate).isPresent()) {
            candidate = base + suffix++;
        }
        User u = new User();
        u.setUsername(candidate);
        u.setEmail(normalizedEmail);
        u.setFullName(verified.fullName() != null && !verified.fullName().isBlank() ? verified.fullName() : candidate);
        u.setPassword(passwordEncoder.encode(UUID.randomUUID().toString()));
        u.setRole(UserRole.USER);
        u.setEmailVerified(true);
        return u;
    }

    private static void requireActive(User user) {
        if (Boolean.TRUE.equals(user.getDisabled())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "Tài khoản đã bị khóa");
        }
    }

    /** Same session handling as password login (AuthApi): rotate the id, store the user. */
    private void establishSession(User user, HttpServletRequest request, HttpServletResponse response) {
        sessionStrategy.onAuthentication(
                new UsernamePasswordAuthenticationToken(user.getUsername(), null, List.of()),
                request, response);
        HttpSession session = request.getSession(true);
        session.setAttribute("user", user);
    }
}
