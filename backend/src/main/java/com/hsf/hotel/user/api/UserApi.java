package com.hsf.hotel.user.api;

import com.hsf.hotel.config.ApiResponse;
import com.hsf.hotel.config.ErrorCodes;
import com.hsf.hotel.common.dto.PasswordDTO;
import com.hsf.hotel.user.dto.UserSummaryDTO;
import com.hsf.hotel.exception.ApiException;
import com.hsf.hotel.exception.BusinessRuleException;
import com.hsf.hotel.exception.ResourceNotFoundException;
import com.hsf.hotel.user.model.User;
import com.hsf.hotel.user.model.UserRole;
import com.hsf.hotel.user.repository.UserRepository;
import com.hsf.hotel.security.AuditActions;
import com.hsf.hotel.admin.service.AuditLogService;
import com.hsf.hotel.user.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Set;

@com.hsf.hotel.config.ApiController
@RequestMapping(com.hsf.hotel.config.ApiPaths.V1 + "/users")
public class UserApi {

    private static final Set<String> ALLOWED_ROLES = java.util.Arrays.stream(UserRole.values())
            .map(Enum::name)
            .collect(java.util.stream.Collectors.toUnmodifiableSet());

    private final UserService userService;
    private final UserRepository userRepository;
    private final AuditLogService auditLogService;

    public UserApi(UserService userService,
                   UserRepository userRepository,
                   AuditLogService auditLogService) {
        this.userService = userService;
        this.userRepository = userRepository;
        this.auditLogService = auditLogService;
    }

    private void requireAdmin(HttpSession session) {
        Object u = session.getAttribute("user");
        if (!(u instanceof User user) || !com.hsf.hotel.security.Authz.atLeast(user, com.hsf.hotel.user.model.UserRole.ADMIN)) {
            throw new ApiException(HttpStatus.FORBIDDEN, ErrorCodes.FORBIDDEN, "Admin only");
        }
    }

    private static User requireUser(HttpSession session) {
        Object u = session.getAttribute("user");
        if (!(u instanceof User user)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHORIZED, "Chưa đăng nhập");
        }
        return user;
    }

    @PutMapping("/me")
    public ResponseEntity<ApiResponse<?>> updatePassword(@Valid @RequestBody PasswordDTO.UpdatePassword req,
                                                      HttpSession session,
                                                      HttpServletRequest request) {
        User user = requireUser(session);
        boolean ok = req.isConfirmed()
                && userService.updateUser(user.getUsername(), req.getCurrentPassword(),
                req.getNewPassword(), req.getConfirmPassword());
        if (!ok) {
            auditLogService.log(user, AuditActions.PASSWORD_CHANGE, "User", user.getId(),
                    "password update failed", request);
            return ResponseEntity.badRequest()
                    .body(ApiResponse.error(ErrorCodes.UPDATE_FAILED, "Failed to update user."));
        }
        auditLogService.log(user, AuditActions.PASSWORD_CHANGE, "User", user.getId(),
                "password updated", request);
        return ResponseEntity.ok(ApiResponse.ok(Map.of("message", "User updated successfully.")));
    }

    @GetMapping
    @Transactional(readOnly = true)
    public ResponseEntity<ApiResponse<?>> list(HttpSession session) {
        requireAdmin(session);
        List<UserSummaryDTO> users = userRepository.findAll().stream()
                .map(UserSummaryDTO::from)
                .toList();
        return ResponseEntity.ok(ApiResponse.ok(users));
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public ResponseEntity<ApiResponse<?>> get(@PathVariable Integer id, HttpSession session) {
        requireAdmin(session);
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User", id));
        return ResponseEntity.ok(ApiResponse.ok(UserSummaryDTO.from(user)));
    }

    @PutMapping("/{id}/role")
    public ResponseEntity<ApiResponse<?>> updateRole(@PathVariable Integer id,
                                                 @Valid @RequestBody PasswordDTO.UpdateRole body,
                                                 HttpSession session,
                                                 HttpServletRequest request) {
        User admin = requireUser(session);
        requireAdmin(session);
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User", id));
        String role = body.getRole() != null ? body.getRole().trim().toUpperCase() : "";
        if (!ALLOWED_ROLES.contains(role)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCodes.BAD_REQUEST,
                    "Role must be USER, STAFF, MANAGER or ADMIN");
        }
        String previousRole = user.getRole();
        user.setRole(role);
        userRepository.save(user);
        userService.announceAccessChange(user.getId(), "role " + previousRole + " -> " + role);
        auditLogService.log(admin, AuditActions.ADMIN_USER_ROLE_CHANGE, "User", user.getId(),
                "role " + previousRole + " -> " + role, request);
        return ResponseEntity.ok(ApiResponse.ok(Map.of("message", "Cập nhật quyền thành công")));
    }

    public static class DisableUserRequest {
        public Boolean disabled;
        public String reason;
    }

    @PatchMapping("/{id}/disabled")
    public ResponseEntity<ApiResponse<?>> setDisabled(@PathVariable Integer id,
                                                   @RequestBody DisableUserRequest body,
                                                   HttpSession session,
                                                   HttpServletRequest request) {
        User admin = requireUser(session);
        requireAdmin(session);
        if (body == null || body.disabled == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCodes.BAD_REQUEST,
                    "Thiếu trường 'disabled'");
        }
        if (Boolean.FALSE.equals(body.disabled)) {
            userService.enableUser(id, admin);
            auditLogService.log(admin, AuditActions.ADMIN_USER_DISABLE, "User", id,
                    "admin re-enabled user", request);
            return ResponseEntity.ok(ApiResponse.ok(Map.of("message", "Đã mở khóa tài khoản")));
        }
        userService.disableUser(id, body.reason, admin);
        auditLogService.log(admin, AuditActions.ADMIN_USER_DISABLE, "User", id,
                "admin disabled user" + (body.reason != null ? " reason=" + body.reason : ""), request);
        return ResponseEntity.ok(ApiResponse.ok(Map.of("message", "Đã vô hiệu hóa tài khoản")));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<?>> delete(@PathVariable Integer id,
                                              HttpSession session,
                                              HttpServletRequest request) {
        User currentUser = requireUser(session);
        requireAdmin(session);
        if (currentUser.getId().equals(id)) {
            throw new BusinessRuleException("SELF_DELETE", "Không thể xóa chính mình!");
        }
        userService.disableUser(id, "Disabled by admin delete action", currentUser);
        auditLogService.log(currentUser, AuditActions.ADMIN_USER_DELETE, "User", id,
                "user disabled by delete action", request);
        return ResponseEntity.ok(ApiResponse.ok(Map.of("message", "Đã vô hiệu hóa user")));
    }
}
