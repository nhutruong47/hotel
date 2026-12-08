package com.hsf.hotel.integration.compliance;

import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.booking.model.BookingStatus;
import com.hsf.hotel.booking.repository.BookingRepository;
import com.hsf.hotel.config.ApiPaths;
import com.hsf.hotel.config.ApiResponse;
import com.hsf.hotel.config.ErrorCodes;
import com.hsf.hotel.exception.ApiException;
import com.hsf.hotel.exception.ForbiddenException;
import com.hsf.hotel.exception.ResourceNotFoundException;
import com.hsf.hotel.integration.common.IntegrationSandboxPolicy;
import com.hsf.hotel.user.model.User;
import com.hsf.hotel.user.model.UserRole;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@com.hsf.hotel.config.ApiController
@RequestMapping(ApiPaths.V1 + "/compliance")
public class ComplianceApi {

    public record IssueEInvoiceRequest(String taxCode, String companyName, String companyAddress, String buyerEmail) {}

    /** A VAT invoice documents a sale that happened: only for bookings that were paid. */
    private static final Set<BookingStatus> INVOICEABLE = Set.of(
            BookingStatus.PAID, BookingStatus.CHECKED_IN, BookingStatus.CHECKED_OUT, BookingStatus.COMPLETED);

    private final EInvoiceService eInvoiceService;
    private final BookingEInvoiceRepository eInvoiceRepository;
    private final EkycService ekycService;
    private final GuestEkycRecordRepository ekycRepository;
    private final BookingRepository bookingRepository;
    private final IntegrationSandboxPolicy sandboxPolicy;

    public ComplianceApi(EInvoiceService eInvoiceService,
                         BookingEInvoiceRepository eInvoiceRepository,
                         EkycService ekycService,
                         GuestEkycRecordRepository ekycRepository,
                         BookingRepository bookingRepository,
                         IntegrationSandboxPolicy sandboxPolicy) {
        this.eInvoiceService = eInvoiceService;
        this.eInvoiceRepository = eInvoiceRepository;
        this.ekycService = ekycService;
        this.ekycRepository = ekycRepository;
        this.bookingRepository = bookingRepository;
        this.sandboxPolicy = sandboxPolicy;
    }

    @GetMapping("/bookings/{bookingId}/einvoice")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getEInvoice(
            @PathVariable Integer bookingId, HttpSession session) {
        loadAuthorizedBooking(bookingId, session);
        return ResponseEntity.ok(ApiResponse.ok(
                eInvoiceRepository.findByBookingId(bookingId)
                        .map(ComplianceApi::toEInvoiceDto)
                        .orElse(Map.of("issued", false))
        ));
    }

    @PostMapping("/bookings/{bookingId}/einvoice")
    public ResponseEntity<ApiResponse<Map<String, Object>>> issueEInvoice(
            @PathVariable Integer bookingId,
            @RequestBody IssueEInvoiceRequest req,
            HttpSession session) {
        sandboxPolicy.requireConfiguredOrSandbox(eInvoiceService.isRealProviderEnabled(), "Hóa đơn điện tử");
        Booking booking = loadAuthorizedBooking(bookingId, session);
        if (!INVOICEABLE.contains(booking.getStatus())) {
            throw new ApiException(HttpStatus.CONFLICT, ErrorCodes.INVALID_BOOKING_STATE,
                    "Chỉ xuất hóa đơn cho đơn đã thanh toán");
        }
        BookingEInvoice inv = eInvoiceService.issueInvoice(
                booking, req.taxCode(), req.companyName(), req.companyAddress(), req.buyerEmail());
        return ResponseEntity.ok(ApiResponse.ok(toEInvoiceDto(inv)));
    }

    @GetMapping("/bookings/{bookingId}/ekyc")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> listEkyc(
            @PathVariable Integer bookingId, HttpSession session) {
        loadAuthorizedBooking(bookingId, session);
        List<Map<String, Object>> list = ekycRepository.findByBookingIdOrderByVerifiedAtDesc(bookingId)
                .stream().map(ComplianceApi::toEkycDto).toList();
        return ResponseEntity.ok(ApiResponse.ok(list));
    }

    @PostMapping(value = "/bookings/{bookingId}/ekyc", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<Map<String, Object>>> submitEkyc(
            @PathVariable Integer bookingId,
            @RequestParam(defaultValue = "CCCD") String documentType,
            @RequestParam(required = false) MultipartFile image,
            @RequestParam(required = false) String fullName,
            @RequestParam(required = false) String idNumber,
            @RequestParam(defaultValue = "VN") String nationality,
            HttpSession session) throws IOException {
        sandboxPolicy.requireConfiguredOrSandbox(ekycService.isRealProviderEnabled(), "eKYC");
        Booking booking = loadAuthorizedBooking(bookingId, session);
        GuestEkycRecord rec = ekycService.verifyDocument(
                booking, documentType, image, fullName, idNumber, nationality);
        return ResponseEntity.ok(ApiResponse.ok(toEkycDto(rec)));
    }

    private static Map<String, Object> toEInvoiceDto(BookingEInvoice inv) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("issued", "ISSUED".equals(inv.getStatus()));
        m.put("id", inv.getId());
        m.put("bookingId", inv.getBooking().getId());
        m.put("provider", inv.getProvider());
        m.put("invoiceNumber", inv.getInvoiceNumber());
        m.put("lookupCode", inv.getLookupCode());
        m.put("pdfUrl", inv.getPdfUrl());
        m.put("taxCode", inv.getTaxCode());
        m.put("companyName", inv.getCompanyName());
        m.put("totalAmount", inv.getTotalAmount());
        m.put("vatAmount", inv.getVatAmount());
        m.put("status", inv.getStatus());
        m.put("issuedAt", inv.getIssuedAt());
        return m;
    }

    private static Map<String, Object> toEkycDto(GuestEkycRecord rec) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", rec.getId());
        m.put("bookingId", rec.getBooking().getId());
        m.put("documentType", rec.getDocumentType());
        m.put("fullName", rec.getFullName());
        m.put("idNumberMasked", rec.getIdNumberMasked());
        m.put("nationality", rec.getNationality());
        m.put("provider", rec.getProvider());
        m.put("confidenceScore", rec.getConfidenceScore());
        m.put("verifiedAt", rec.getVerifiedAt());
        return m;
    }

    private Booking loadAuthorizedBooking(Integer bookingId, HttpSession session) {
        User u = (User) session.getAttribute("user");
        if (u == null) throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHORIZED, "Vui lòng đăng nhập");
        Booking b = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy booking #" + bookingId));
        if (!u.getRoleEnum().includes(UserRole.STAFF) && (b.getUser() == null || !b.getUser().getId().equals(u.getId()))) {
            throw new ForbiddenException("Không có quyền truy cập đơn đặt phòng này");
        }
        return b;
    }
}
