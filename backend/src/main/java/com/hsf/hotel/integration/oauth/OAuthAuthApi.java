package com.hsf.hotel.integration.oauth;

import com.hsf.hotel.admin.service.AuditLogService;
import com.hsf.hotel.config.ApiPaths;
import com.hsf.hotel.config.ApiResponse;
import com.hsf.hotel.security.AuditActions;
import com.hsf.hotel.user.model.User;
import com.hsf.hotel.user.model.UserRole;
import com.hsf.hotel.user.repository.UserRepository;
import com.hsf.hotel.user.service.EmailNormalizer;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@com.hsf.hotel.config.ApiController
@RequestMapping(ApiPaths.V1 + "/auth/oauth")
public class OAuthAuthApi {

    public static class OAuthLoginRequest {
        @NotBlank
        public String idToken;
        public String fullName;
    }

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

    @GetMapping("/providers")
    public ResponseEntity<ApiResponse<Map<String, Boolean>>> getEnabledProviders() {
        return ResponseEntity.ok(ApiResponse.ok(Map.of(
                "google", verifierService.isGoogleConfigured(),
                "apple", verifierService.isAppleConfigured()
        )));
    }

    @PostMapping("/google")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> loginWithGoogle(
            @Valid @RequestBody OAuthLoginRequest req,
            HttpServletRequest request,
            HttpServletResponse response) {
        var verified = verifierService.verifyGoogleIdToken(req.idToken);
        User user = resolveOrCreateUser(verified);
        establishSession(user, request, response);
        auditLogService.log(user, AuditActions.LOGIN_SUCCESS, "User", user.getId(),
                "oauth=GOOGLE username=" + user.getUsername(), request);
        return ResponseEntity.ok(ApiResponse.ok(publicUser(user)));
    }

    @PostMapping("/apple")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> loginWithApple(
            @Valid @RequestBody OAuthLoginRequest req,
            HttpServletRequest request,
            HttpServletResponse response) {
        var verified = verifierService.verifyAppleIdToken(req.idToken, req.fullName);
        User user = resolveOrCreateUser(verified);
        establishSession(user, request, response);
        auditLogService.log(user, AuditActions.LOGIN_SUCCESS, "User", user.getId(),
                "oauth=APPLE username=" + user.getUsername(), request);
        return ResponseEntity.ok(ApiResponse.ok(publicUser(user)));
    }

    private User resolveOrCreateUser(OAuthTokenVerifierService.VerifiedOAuthUser verified) {
        Optional<UserOAuthIdentity> existing = oauthIdentityRepository
                .findByProviderAndProviderUserId(verified.provider(), verified.subject());
        if (existing.isPresent()) {
            return existing.get().getUser();
        }

        String normalizedEmail = EmailNormalizer.normalize(verified.email());
        User user = userRepository.findByEmailIgnoreCase(normalizedEmail).orElseGet(() -> {
            User u = new User();
            String base = normalizedEmail.contains("@")
                    ? normalizedEmail.substring(0, normalizedEmail.indexOf('@')).replaceAll("[^a-zA-Z0-9._-]", "")
                    : "guest";
            if (base.length() < 3) base = "guest";
            String candidate = base;
            int suffix = 1;
            while (userRepository.findByUsername(candidate).isPresent()) {
                candidate = base + suffix++;
            }
            u.setUsername(candidate);
            u.setEmail(normalizedEmail);
            u.setFullName(verified.fullName() != null ? verified.fullName() : candidate);
            u.setPassword(passwordEncoder.encode(UUID.randomUUID().toString()));
            u.setRole(UserRole.USER);
            u.setEmailVerified(true);
            return userRepository.save(u);
        });

        if (!Boolean.TRUE.equals(user.getEmailVerified())) {
            user.setEmailVerified(true);
            userRepository.save(user);
        }
        oauthIdentityRepository.save(new UserOAuthIdentity(user, verified.provider(), verified.subject(), normalizedEmail));
        return user;
    }

    private void establishSession(User user, HttpServletRequest request, HttpServletResponse response) {
        var authorities = List.of(new SimpleGrantedAuthority("ROLE_" + user.getRoleEnum().name()));
        var auth = new UsernamePasswordAuthenticationToken(user.getUsername(), null, authorities);
        sessionStrategy.onAuthentication(auth, request, response);
        SecurityContextHolder.getContext().setAuthentication(auth);
        HttpSession session = request.getSession(true);
        session.setAttribute("user", user);
    }

    private static Map<String, Object> publicUser(User user) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", user.getId());
        map.put("username", user.getUsername());
        map.put("email", user.getEmail());
        map.put("fullName", user.getFullName());
        map.put("role", user.getRoleEnum().name());
        map.put("emailVerified", Boolean.TRUE.equals(user.getEmailVerified()));
        return map;
    }
}
