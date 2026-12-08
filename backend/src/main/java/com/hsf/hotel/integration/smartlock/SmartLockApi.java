package com.hsf.hotel.integration.smartlock;

import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.booking.model.BookingStatus;
import com.hsf.hotel.booking.repository.BookingRepository;
import com.hsf.hotel.config.ApiPaths;
import com.hsf.hotel.config.ApiResponse;
import com.hsf.hotel.config.ErrorCodes;
import com.hsf.hotel.exception.ApiException;
import com.hsf.hotel.exception.ForbiddenException;
import com.hsf.hotel.exception.ResourceNotFoundException;
import com.hsf.hotel.user.model.User;
import com.hsf.hotel.user.model.UserRole;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

@com.hsf.hotel.config.ApiController
@RequestMapping(ApiPaths.V1 + "/smartlock")
public class SmartLockApi {

    private final SmartLockService smartLockService;
    private final BookingAccessCodeRepository codeRepository;
    private final BookingRepository bookingRepository;

    public SmartLockApi(SmartLockService smartLockService,
                        BookingAccessCodeRepository codeRepository,
                        BookingRepository bookingRepository) {
        this.smartLockService = smartLockService;
        this.codeRepository = codeRepository;
        this.bookingRepository = bookingRepository;
    }

    @GetMapping("/booking/{bookingId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getForBooking(
            @PathVariable Integer bookingId, HttpSession session) {
        loadAuthorizedBooking(bookingId, session);
        var opt = codeRepository.findTopByBookingIdOrderByCreatedAtDesc(bookingId)
                .filter(c -> "ACTIVE".equals(c.getStatus()));
        return ResponseEntity.ok(ApiResponse.ok(opt.map(SmartLockApi::toDto).orElse(Map.of("provisioned", false))));
    }

    @PostMapping("/booking/{bookingId}/provision")
    public ResponseEntity<ApiResponse<Map<String, Object>>> provision(
            @PathVariable Integer bookingId, HttpSession session) {
        requireStaff(session);
        if (!smartLockService.isUsable()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "INTEGRATION_NOT_CONFIGURED",
                    "Khóa thông minh chưa được cấu hình");
        }
        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy booking #" + bookingId));
        if (booking.getStatus() != BookingStatus.PAID && booking.getStatus() != BookingStatus.CHECKED_IN) {
            throw new ApiException(HttpStatus.CONFLICT, ErrorCodes.INVALID_BOOKING_STATE,
                    "Chỉ cấp mã mở cửa cho đơn đã thanh toán");
        }
        BookingAccessCode code = smartLockService.provisionForBooking(booking);
        return ResponseEntity.ok(ApiResponse.ok(toDto(code)));
    }

    @PostMapping("/booking/{bookingId}/revoke")
    public ResponseEntity<ApiResponse<Map<String, Object>>> revoke(
            @PathVariable Integer bookingId, HttpSession session) {
        requireStaff(session);
        int count = smartLockService.revokeForBooking(bookingId);
        return ResponseEntity.ok(ApiResponse.ok(Map.of("bookingId", bookingId, "revokedCount", count)));
    }

    private static Map<String, Object> toDto(BookingAccessCode c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("provisioned", true);
        m.put("id", c.getId());
        m.put("bookingId", c.getBooking().getId());
        m.put("provider", c.getProvider());
        m.put("pinCode", c.getPinCode());
        m.put("validFrom", c.getValidFrom());
        m.put("validTo", c.getValidTo());
        m.put("status", c.getStatus());
        return m;
    }

    private Booking loadAuthorizedBooking(Integer bookingId, HttpSession session) {
        User u = (User) session.getAttribute("user");
        if (u == null) throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHORIZED, "Vui lòng đăng nhập");
        Booking b = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy booking #" + bookingId));
        if (!u.getRoleEnum().includes(UserRole.STAFF) && (b.getUser() == null || !b.getUser().getId().equals(u.getId()))) {
            throw new ForbiddenException("Không có quyền xem mã mở cửa của đơn này");
        }
        return b;
    }

    private static void requireStaff(HttpSession session) {
        User u = (User) session.getAttribute("user");
        if (u == null) throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHORIZED, "Vui lòng đăng nhập");
        if (!u.getRoleEnum().includes(UserRole.STAFF)) throw new ForbiddenException("Yêu cầu quyền nhân viên trở lên");
    }
}
