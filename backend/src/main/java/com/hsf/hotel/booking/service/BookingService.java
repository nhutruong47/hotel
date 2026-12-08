package com.hsf.hotel.booking.service;
import com.hsf.hotel.voucher.service.VoucherService;
import com.hsf.hotel.payment.model.Payment;
import com.hsf.hotel.notification.service.NotificationService;
import com.hsf.hotel.notification.service.NotificationProducer;

import com.hsf.hotel.booking.dto.BookingDTO;
import com.hsf.hotel.notification.dto.NotificationEvent;
import com.hsf.hotel.exception.BusinessRuleException;
import com.hsf.hotel.exception.ForbiddenException;
import com.hsf.hotel.exception.ResourceNotFoundException;
import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.booking.model.BookingStatus;
import com.hsf.hotel.booking.model.BookingStateMachine;
import com.hsf.hotel.booking.model.Occupancy;
import com.hsf.hotel.notification.model.NotificationType;
import com.hsf.hotel.room.model.Room;
import com.hsf.hotel.user.model.User;
import com.hsf.hotel.voucher.model.Voucher;
import com.hsf.hotel.booking.model.BookingStatusTransition;
import com.hsf.hotel.booking.repository.BookingRepository;
import com.hsf.hotel.booking.repository.BookingStatusTransitionRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import com.hsf.hotel.room.dto.RoomStatsDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

/**
 * Domain logic for villa bookings. Encapsulates the booking workflow
 * (PENDING_PAYMENT -> PAID -> CHECKED_IN -> CHECKED_OUT -> COMPLETED)
 * and the cancellation refund policy.
 *
 * <p>Race conditions are mitigated by:
 * <ul>
 *   <li>A pessimistic row-lock on the room when checking availability.</li>
 *   <li>All voucher mutations inside the same transaction as the booking.</li>
 * </ul>
 */
@Service
public class BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingService.class);
    private static final int FULL_REFUND_DAYS = 3;
    private static final int PARTIAL_REFUND_DAYS = 1;
    private static final int FULL_REFUND_PERCENT = 100;
    private static final int PARTIAL_REFUND_PERCENT = 50;
    private static final BigDecimal PERCENT_DIVISOR = BigDecimal.valueOf(100);

    /** Pricing rules (ADR-0009). Setter-injected so manual construction in tests keeps working. */
    private PricingPolicy pricingPolicy = PricingPolicy.defaults();

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setPricingPolicy(PricingPolicy pricingPolicy) {
        if (pricingPolicy != null) {
            this.pricingPolicy = pricingPolicy;
        }
    }

    private final BookingRepository bookingRepository;
    private final BookingStatusTransitionRepository transitionRepository;
    private final NotificationProducer notificationProducer;
    private final VoucherService voucherService;
    private final EntityManager entityManager;
    private final NotificationService notificationService;
    private final com.hsf.hotel.room.repository.VillaMaintenanceRepository maintenanceRepository;
    private final int holdMinutes;
    private final String adminEmail;
    /** Occupancy owned by other modules, e.g. OTA iCal blocks (ADR-0013). */
    private List<ExternalOccupancyCheck> externalOccupancyChecks = List.of();

    public BookingService(BookingRepository bookingRepository,
                          BookingStatusTransitionRepository transitionRepository,
                          NotificationProducer notificationProducer,
                          VoucherService voucherService,
                          EntityManager entityManager,
                          NotificationService notificationService,
                          @org.springframework.beans.factory.annotation.Autowired(required = false)
                          com.hsf.hotel.room.repository.VillaMaintenanceRepository maintenanceRepository,
                          @Value("${app.booking.hold-minutes:15}") int holdMinutes,
                          @Value("${app.admin.email:admin@hotel.com}") String adminEmail) {
        this.bookingRepository = bookingRepository;
        this.transitionRepository = transitionRepository;
        this.notificationProducer = notificationProducer;
        this.voucherService = voucherService;
        this.entityManager = entityManager;
        this.notificationService = notificationService;
        this.maintenanceRepository = maintenanceRepository;
        this.holdMinutes = holdMinutes;
        this.adminEmail = adminEmail;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setExternalOccupancyChecks(List<ExternalOccupancyCheck> checks) {
        this.externalOccupancyChecks = checks != null ? List.copyOf(checks) : List.of();
    }

    /* ---------------- queries ---------------- */

    public List<Booking> getUserBookings(User user) {
        return bookingRepository.findByUserOrderByCreatedAtDesc(user);
    }

    public Optional<Booking> getBookingById(Integer id) {
        return bookingRepository.findById(id);
    }

    public List<Booking> getAllBookings() {
        return bookingRepository.findAllByOrderByCreatedAtDesc();
    }

    public long countAll() {
        return bookingRepository.count();
    }

    public long countByStatus(BookingStatus status) {
        return bookingRepository.countByStatus(status);
    }

    public List<Booking> getRecentBookings(int limit) {
        return bookingRepository.findAll(org.springframework.data.domain.PageRequest.of(0, limit, org.springframework.data.domain.Sort.by("createdAt").descending())).getContent();
    }
    
    public List<Booking> getRecentBookingsByStatus(BookingStatus status, int limit) {
        return bookingRepository.findByStatus(status, org.springframework.data.domain.PageRequest.of(0, limit, org.springframework.data.domain.Sort.by("createdAt").descending())).getContent();
    }

    public List<Booking> getTodayBookings() {
        return bookingRepository.findByCheckInDate(LocalDate.now());
    }

    public List<Booking> getBookingsByStatus(BookingStatus status) {
        return bookingRepository.findByStatusOrderByCreatedAtDesc(status);
    }

    public List<RoomStatsDto> getMostBookedRooms() {
        return bookingRepository.findMostBookedRooms();
    }

    public List<RoomStatsDto> getMostRatingRooms() {
        return bookingRepository.findMostratingRooms();
    }

    public BigDecimal getMonthlyRevenue() {
        LocalDate startOfMonth = LocalDate.now().withDayOfMonth(1);
        LocalDate endOfMonth = startOfMonth.plusMonths(1);
        return bookingRepository.findSuccessfulBookingsInDateRange(startOfMonth, endOfMonth).stream()
                .map(Booking::getTotalPrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /* ---------------- pricing & availability ---------------- */

    /** Pricing breakdown record returned by calculatePricing. */
    public record PricingBreakdown(
            BigDecimal subtotal,
            BigDecimal serviceFee,
            BigDecimal taxAmount,
            BigDecimal total
    ) {}

    /** Legacy method — returns total only. */
    public BigDecimal calculateTotalPrice(Room room, LocalDate checkIn, LocalDate checkOut) {
        return calculatePricing(room, checkIn, checkOut).total();
    }

    /** Full pricing breakdown: subtotal + service fee + tax = total. */
    public PricingBreakdown calculatePricing(Room room, LocalDate checkIn, LocalDate checkOut) {
        return calculatePricing(room, checkIn, checkOut, null);
    }

    public PricingBreakdown calculatePricing(Room room, LocalDate checkIn, LocalDate checkOut, Integer guests) {
        PricingPolicy.Quote q = pricingPolicy.quote(
                pricingPolicy.subtotal(room, checkIn, checkOut, guests), BigDecimal.ZERO);
        return new PricingBreakdown(q.subtotal(), q.serviceFee(), q.taxAmount(), q.total());
    }

    /** Result of resolving a voucher/promotion code against a stay (no usage consumed). */
    public record DiscountResolution(String appliedCode, BigDecimal discount,
                                     Voucher voucher, com.hsf.hotel.promotion.model.Promotion promotion) {
        static DiscountResolution none() {
            return new DiscountResolution(null, BigDecimal.ZERO, null, null);
        }
    }

    /** Full server-side quote (subtotal, discount, fee, VAT, total) for a prospective stay. */
    public record BookingQuote(PricingPolicy.Quote pricing, String appliedCode) {}

    /**
     * Prices a prospective stay including an optional discount code, without
     * consuming the code. Throws {@link BusinessRuleException} with the same codes
     * {@link #createBooking} would, so previews and bookings never disagree.
     */
    public BookingQuote quote(Room room, LocalDate checkIn, LocalDate checkOut, Integer guests, String code) {
        BigDecimal subtotal = pricingPolicy.subtotal(room, checkIn, checkOut, guests);
        DiscountResolution discount = resolveDiscount(code, room, checkIn, checkOut, subtotal);
        return new BookingQuote(pricingPolicy.quote(subtotal, discount.discount()), discount.appliedCode());
    }

    /** Validates a voucher/promotion code for a stay and computes its discount. */
    DiscountResolution resolveDiscount(String code, Room room, LocalDate checkIn, LocalDate checkOut,
                                       BigDecimal subtotal) {
        if (code == null || code.trim().isEmpty()) {
            return DiscountResolution.none();
        }
        VoucherService.VoucherValidationResult vres = voucherService.validateVoucher(code);
        if (!vres.valid) {
            throw new BusinessRuleException("VOUCHER_INVALID",
                    vres.message != null ? vres.message : "Voucher không hợp lệ");
        }
        BigDecimal discount = BigDecimal.ZERO;
        if (vres.voucher != null) {
            Voucher v = vres.voucher;
            discount = Boolean.TRUE.equals(v.getPercent())
                    ? subtotal.multiply(v.getAmount()).divide(PERCENT_DIVISOR, 0, RoundingMode.HALF_UP)
                    : v.getAmount();
            return new DiscountResolution(v.getCode(), cap(discount, subtotal), v, null);
        }
        if (vres.promotion != null) {
            com.hsf.hotel.promotion.model.Promotion p = vres.promotion;
            if (p.getRooms() != null && !p.getRooms().isEmpty()
                    && p.getRooms().stream().noneMatch(r -> r.getId() != null && r.getId().equals(room.getId()))) {
                throw new BusinessRuleException("PROMOTION_INVALID_FOR_ROOM",
                        "Mã ưu đãi này không áp dụng cho villa đã chọn");
            }
            long nights = ChronoUnit.DAYS.between(checkIn, checkOut);
            if (p.getMinimumNights() != null && nights < p.getMinimumNights()) {
                throw new BusinessRuleException("PROMOTION_MIN_NIGHTS_NOT_MET",
                        "Mã ưu đãi yêu cầu đặt tối thiểu " + p.getMinimumNights() + " đêm");
            }
            if (p.getMinimumBookingAmount() != null && subtotal.compareTo(p.getMinimumBookingAmount()) < 0) {
                throw new BusinessRuleException("PROMOTION_MIN_AMOUNT_NOT_MET",
                        "Mã ưu đãi yêu cầu giá trị đặt phòng tối thiểu từ " + p.getMinimumBookingAmount());
            }
            if (p.getDiscountPercent() != null) {
                discount = subtotal.multiply(p.getDiscountPercent()).divide(PERCENT_DIVISOR, 0, RoundingMode.HALF_UP);
            } else if (p.getDiscountAmount() != null) {
                discount = p.getDiscountAmount();
            }
            return new DiscountResolution(p.getPromoCode(), cap(discount, subtotal), null, p);
        }
        return DiscountResolution.none();
    }

    private static BigDecimal cap(BigDecimal discount, BigDecimal subtotal) {
        if (discount == null || discount.signum() < 0) return BigDecimal.ZERO;
        return discount.compareTo(subtotal) > 0 ? subtotal : discount;
    }

    /** Q11 (ADR-0009): overnight stays must respect the villa's min/max stay; day-use is exempt. */
    private static void validateStayLength(Room room, LocalDate checkIn, LocalDate checkOut) {
        long nights = ChronoUnit.DAYS.between(checkIn, checkOut);
        if (nights <= 0) {
            return;
        }
        Integer min = room.getMinimumStay();
        if (min != null && min > 0 && nights < min) {
            throw new BusinessRuleException("MIN_STAY_NOT_MET",
                    "Villa yêu cầu lưu trú tối thiểu " + min + " đêm");
        }
        Integer max = room.getMaximumStay();
        if (max != null && max > 0 && nights > max) {
            throw new BusinessRuleException("MAX_STAY_EXCEEDED",
                    "Villa chỉ nhận lưu trú tối đa " + max + " đêm");
        }
    }

    /**
     * Natural idempotency for booking creation: if the only conflicting booking is
     * this guest's own still-valid hold for exactly the same stay, it is a replay.
     */
    private static Booking findIdempotentReplay(List<Booking> conflicts, User user,
                                                LocalDate checkIn, LocalDate checkOut, Integer guests) {
        if (conflicts == null || conflicts.size() != 1 || user == null || user.getId() == null) {
            return null;
        }
        Booking existing = conflicts.get(0);
        boolean sameGuest = existing.getUser() != null && user.getId().equals(existing.getUser().getId());
        boolean sameStay = checkIn.equals(existing.getCheckInDate()) && checkOut.equals(existing.getCheckOutDate())
                && java.util.Objects.equals(guests, existing.getGuests());
        boolean liveHold = existing.getStatus() == BookingStatus.PENDING_PAYMENT
                && (existing.getHoldExpiresAt() == null || existing.getHoldExpiresAt().isAfter(LocalDateTime.now()));
        return sameGuest && sameStay && liveHold ? existing : null;
    }

    /** Return the voucher/promotion use consumed by a booking that never settled. */
    private void releaseDiscount(Booking booking) {
        if (booking.getAppliedVoucherCode() == null) {
            return;
        }
        try {
            voucherService.releaseDiscountCode(booking.getAppliedVoucherCode());
        } catch (Exception ex) {
            log.warn("Failed to release discount code {} for booking #{}: {}",
                    booking.getAppliedVoucherCode(), booking.getId(), ex.getMessage());
        }
    }

    /**
     * Re-checks availability inside a transaction with a pessimistic write lock
     * on the room row to prevent the classic "two users book the same dates"
     * race condition. Also checks against scheduled villa maintenance.
     */
    public boolean isRoomAvailable(Room room, LocalDate checkIn, LocalDate checkOut) {
        if (!Boolean.TRUE.equals(room.getIsAvailable())) {
            return false;
        }
        LocalDate occupiedUntil = Occupancy.exclusiveEnd(checkIn, checkOut);
        boolean hasBookingConflict = !bookingRepository.findConflictingBookings(room, checkIn, occupiedUntil).isEmpty();
        if (hasBookingConflict) return false;

        if (maintenanceRepository != null) {
            boolean hasMaintenanceConflict = !maintenanceRepository.findConflictingMaintenances(room, checkIn, occupiedUntil).isEmpty();
            if (hasMaintenanceConflict) return false;
        }
        for (ExternalOccupancyCheck check : externalOccupancyChecks) {
            if (check.isOccupied(room.getId(), checkIn, occupiedUntil)) return false;
        }
        return true;
    }

    /* ---------------- mutations ---------------- */

    /**
     * Persist a new booking with optional voucher. Performed in a single
     * transaction so availability, voucher consumption, and audit fields all
     * commit together.
     */
    @Transactional
    public Booking createBooking(User user, Room room, LocalDate checkIn, LocalDate checkOut,
                                 String guestName, String guestPhone, String guestEmail,
                                 Integer guests, String notes, String voucherCode) {

        validateDates(checkIn, checkOut);

        Room lockedRoom = entityManager.find(Room.class, room.getId(), LockModeType.PESSIMISTIC_WRITE);
        if (lockedRoom == null) {
            throw new ResourceNotFoundException("Room", room.getId());
        }

        LocalDate occupiedUntil = Occupancy.exclusiveEnd(checkIn, checkOut);
        List<Booking> conflicts = bookingRepository.findConflictingBookingsForUpdate(lockedRoom, checkIn, occupiedUntil);
        Booking replay = findIdempotentReplay(conflicts, user, checkIn, checkOut, guests);
        if (replay != null) {
            // Same guest re-submitting the same stay (double click, network retry):
            // return the hold they already own instead of a confusing 409.
            log.info("Idempotent replay of booking #{} for user {}", replay.getId(), user.getUsername());
            return replay;
        }
        if (!conflicts.isEmpty() || !Boolean.TRUE.equals(lockedRoom.getIsAvailable())) {
            throw new BusinessRuleException("ROOM_UNAVAILABLE", "Phòng đã được đặt trong khoảng thời gian này");
        }
        validateStayLength(lockedRoom, checkIn, checkOut);

        if (maintenanceRepository != null) {
            var maintConflicts = maintenanceRepository.findConflictingMaintenances(lockedRoom, checkIn, occupiedUntil);
            if (!maintConflicts.isEmpty()) {
                throw new BusinessRuleException("ROOM_IN_MAINTENANCE", "Phòng đang trong lịch bảo trì vào thời gian này");
            }
        }

        if (guests != null && lockedRoom.getCapacity() != null && guests > lockedRoom.getCapacity()) {
            throw new BusinessRuleException("GUEST_LIMIT_EXCEEDED",
                    "Số khách vượt quá sức chứa của phòng (tối đa " + lockedRoom.getCapacity() + ")");
        }

        BigDecimal subtotal = pricingPolicy.subtotal(lockedRoom, checkIn, checkOut, guests);
        DiscountResolution resolved = resolveDiscount(voucherCode, lockedRoom, checkIn, checkOut, subtotal);
        if (resolved.voucher() != null) {
            boolean consumed = voucherService.consumeVoucher(resolved.voucher());
            if (!consumed) {
                throw new BusinessRuleException("VOUCHER_EXHAUSTED",
                        "Voucher vừa được sử dụng bởi giao dịch khác, vui lòng thử lại");
            }
        } else if (resolved.promotion() != null) {
            int updated = entityManager.createQuery("UPDATE Promotion p SET p.currentUses = COALESCE(p.currentUses, 0) + 1 WHERE p.id = :id AND (p.maximumUses IS NULL OR COALESCE(p.currentUses, 0) < p.maximumUses)")
                    .setParameter("id", resolved.promotion().getId())
                    .executeUpdate();
            if (updated == 0) {
                throw new BusinessRuleException("PROMOTION_EXHAUSTED", "Mã ưu đãi đã hết lượt sử dụng");
            }
        }
        // Fee and VAT are charged on the discounted amount (ADR-0009 Q7).
        PricingPolicy.Quote pricing = pricingPolicy.quote(subtotal, resolved.discount());
        String appliedCode = resolved.appliedCode();
        BigDecimal discount = pricing.discount();
        BigDecimal finalPrice = pricing.total();

        LocalDateTime now = LocalDateTime.now();
        Booking booking = new Booking();
        booking.setUser(user);
        booking.setRoom(lockedRoom);
        booking.setCheckInDate(checkIn);
        booking.setCheckOutDate(checkOut);
        booking.setGuestName(guestName);
        booking.setGuestPhone(guestPhone);
        booking.setGuestEmail(guestEmail);
        booking.setGuests(guests);
        booking.setNotes(notes);
        booking.setStatus(BookingStatus.PENDING_PAYMENT);
        // A single expiry instant governs both payment and inventory hold.
        LocalDateTime expiresAt = now.plusMinutes(holdMinutes);
        booking.setHoldExpiresAt(expiresAt);
        // Kept synchronized during the compatibility window. New code treats
        // holdExpiresAt as the only inventory/payment expiry source of truth.
        booking.setPaymentDeadline(expiresAt);
        booking.setSubtotalPrice(pricing.subtotal());
        booking.setServiceFee(pricing.serviceFee());
        booking.setTaxAmount(pricing.taxAmount());
        booking.setTotalPrice(finalPrice);
        booking.setAppliedVoucherCode(appliedCode);
        // V16: typed references next to the legacy code column (expand step).
        booking.setVoucherId(resolved.voucher() != null ? resolved.voucher().getId() : null);
        booking.setPromotionId(resolved.promotion() != null ? resolved.promotion().getId() : null);
        booking.setDiscountAmount(discount);

        Booking saved = bookingRepository.save(booking);
        recordTransition(saved, null, BookingStatus.PENDING_PAYMENT, user, "Created new booking in PENDING_PAYMENT state");
        log.info("New booking #{} created for user {} on room {} ({}->{}) total={}",
                saved.getId(), user.getUsername(), lockedRoom.getRoomNumber(), checkIn, checkOut, finalPrice);
        NotificationEvent event = new NotificationEvent("NEW_BOOKING_ADMIN", saved.getId());
        event.setAdminEmail(adminEmail);
        notificationProducer.sendEmailNotification(event);
        return saved;
    }

    @Transactional
    public Booking saveBooking(Booking booking) {
        return bookingRepository.save(booking);
    }

    @Transactional
    public Booking markAsCompleted(Integer bookingId, User adminUser) {
        Booking booking = loadOrThrow(bookingId);
        if (booking.getStatus() != BookingStatus.CHECKED_OUT) {
            throw new BusinessRuleException("INVALID_STATE",
                    "Chỉ có thể hoàn thành đơn đã trả phòng (hiện tại: " + booking.getStatus() + ")");
        }
        if (booking.getCheckOutDate().isAfter(LocalDate.now())) {
            throw new BusinessRuleException("TOO_EARLY",
                    "Chưa đến ngày trả phòng, không thể đánh dấu hoàn thành");
        }
        BookingStatus oldStatus = booking.getStatus();
        BookingStateMachine.requireTransition(oldStatus, BookingStatus.COMPLETED);
        booking.setStatus(BookingStatus.COMPLETED);
        Booking saved = bookingRepository.save(booking);
        recordTransition(saved, oldStatus, BookingStatus.COMPLETED, adminUser, "Marked as completed by admin");
        log.info("Booking #{} marked as completed by {}", bookingId, adminUser.getUsername());
        return saved;
    }

    @Transactional
    public Booking confirmPayment(Integer bookingId, String transactionRef, BigDecimal amount) {
        Booking booking = loadForUpdateOrThrow(bookingId);
        if (booking.getStatus() != BookingStatus.PENDING_PAYMENT) {
            throw new BusinessRuleException("INVALID_STATE",
                    "Đơn không ở trạng thái hợp lệ để thanh toán (hiện tại: " + booking.getStatus() + ")");
        }
        if (amount == null || amount.signum() <= 0) {
            throw new BusinessRuleException("INVALID_PAYMENT_AMOUNT", "Số tiền thanh toán phải lớn hơn 0");
        }
        BigDecimal expectedAmount = booking.getTotalPrice() != null ? booking.getTotalPrice() : BigDecimal.ZERO;
        if (expectedAmount.compareTo(amount) != 0) {
            throw new BusinessRuleException("PAYMENT_AMOUNT_MISMATCH",
                    "Số tiền thanh toán không khớp với tổng giá trị đơn");
        }
        BookingStatus oldStatus = booking.getStatus();
        BookingStateMachine.requireTransition(oldStatus, BookingStatus.PAID);
        booking.setStatus(BookingStatus.PAID);
        booking.setPaidAt(LocalDateTime.now());
        if (transactionRef != null) {
            booking.setNotes(
                    (booking.getNotes() != null ? booking.getNotes() + "\n" : "")
                            + "Payment ref: " + transactionRef);
        }
        Booking saved = bookingRepository.save(booking);
        recordTransition(saved, oldStatus, BookingStatus.PAID, null, "Payment confirmed: " + transactionRef);
        log.info("Payment confirmed for booking #{} (ref={}) amount={}",
                bookingId, transactionRef, amount);
        NotificationEvent event = new NotificationEvent("PAYMENT_ADMIN", saved.getId());
        event.setAdminEmail(adminEmail);
        notificationProducer.sendEmailNotification(event);
        return saved;
    }

    public List<Booking> getExpiredPaymentBookings() {
        return bookingRepository.findExpiredHoldBookings(LocalDateTime.now());
    }

    /**
     * Expire a held booking whose payment deadline has elapsed. Called by the
     * scheduler. The booking is flipped to {@link BookingStatus#EXPIRED},
     * audited, the consumed voucher unit is returned, and the user is
     * notified by email + in-app banner. No-op if the booking is no longer
     * in PENDING_PAYMENT (avoids racing with a late payment confirmation).
     */
    @Transactional
    public Booking expireHold(Integer bookingId) {
        Booking booking = loadOrThrow(bookingId);
        if (booking.getStatus() != BookingStatus.PENDING_PAYMENT) {
            return booking;
        }
        BookingStatus oldStatus = booking.getStatus();
        BookingStateMachine.requireTransition(oldStatus, BookingStatus.EXPIRED);

        releaseDiscount(booking);

        booking.setStatus(BookingStatus.EXPIRED);
        booking.setCancelledAt(LocalDateTime.now());
        booking.setCancelledBy("system-scheduler");
        booking.setCancellationReason(booking.getCancellationReason() != null
                ? booking.getCancellationReason()
                : "Auto-expired: payment deadline reached");
        Booking saved = bookingRepository.save(booking);
        recordTransition(saved, oldStatus, BookingStatus.EXPIRED, null,
                "Hold auto-expired by scheduler");
        return saved;
    }

    /**
     * Promote a checked-out booking whose checkout date is in the past to
     * {@link BookingStatus#COMPLETED}. No-op if the booking has already moved
     * on (e.g. an admin marked it manually).
     */
    @Transactional
    public Booking completeOverdueBooking(Integer bookingId) {
        Booking booking = loadOrThrow(bookingId);
        if (booking.getStatus() != BookingStatus.CHECKED_OUT) {
            return booking;
        }
        BookingStatus oldStatus = booking.getStatus();
        BookingStateMachine.requireTransition(oldStatus, BookingStatus.COMPLETED);
        booking.setStatus(BookingStatus.COMPLETED);
        Booking saved = bookingRepository.save(booking);
        recordTransition(saved, oldStatus, BookingStatus.COMPLETED, null,
                "Auto-completed by scheduler");
        return saved;
    }

    /**
     * Promote a paid booking whose checkout date is in the past without an
     * intervening check-in to {@link BookingStatus#NO_SHOW}. This is the
     * inverse of {@link #markAsNoShow(Integer, User)} but acts on a set of
     * rows the scheduler discovers on its own.
     */
    @Transactional
    public Booking markNoShowOverdue(Integer bookingId) {
        Booking booking = loadOrThrow(bookingId);
        if (booking.getStatus() != BookingStatus.PAID) {
            return booking;
        }
        BookingStatus oldStatus = booking.getStatus();
        BookingStateMachine.requireTransition(oldStatus, BookingStatus.NO_SHOW);
        booking.setStatus(BookingStatus.NO_SHOW);
        Booking saved = bookingRepository.save(booking);
        recordTransition(saved, oldStatus, BookingStatus.NO_SHOW, null,
                "No-show flagged by scheduler");
        return saved;
    }

    @Transactional
    public Booking cancelBooking(Integer bookingId, User user) {
        return cancelBooking(bookingId, user, "Cancelled by user");
    }

    @Transactional
    public Booking cancelBooking(Integer bookingId, User user, String reason) {
        return cancelBooking(bookingId, user, reason, null, null, null);
    }

    @Transactional
    public Booking cancelBooking(Integer bookingId, User user, String reason,
                                 String refundBankName, String refundAccountNumber, String refundAccountName) {
        Booking booking = loadOrThrow(bookingId);
        // RBAC matrix: guests cancel their own booking; administrative cancellation is ADMIN only.
        if (!com.hsf.hotel.security.Authz.ownerOrAtLeast(user, booking.getUser().getId(),
                com.hsf.hotel.user.model.UserRole.ADMIN)) {
            throw new ForbiddenException("Bạn không có quyền hủy đơn này");
        }
        if (booking.getStatus() == BookingStatus.CANCELLED) {
            throw new BusinessRuleException("ALREADY_CANCELLED", "Đơn đặt phòng đã được hủy trước đó");
        }
        if (booking.getStatus() == BookingStatus.COMPLETED) {
            throw new BusinessRuleException("ALREADY_COMPLETED", "Không thể hủy đơn đã hoàn thành");
        }
        BookingStatus oldStatus = booking.getStatus();
        BookingStateMachine.requireTransition(oldStatus, BookingStatus.CANCELLED);

        // If the booking consumed a voucher/promotion use but the charge never
        // settled, return the use so the next guest can redeem the code.
        if (oldStatus == BookingStatus.PENDING_PAYMENT) {
            releaseDiscount(booking);
        }

        booking.setStatus(BookingStatus.CANCELLED);
        booking.setCancelledAt(LocalDateTime.now());
        booking.setCancelledBy(user != null ? user.getUsername() : "system");
        if (refundBankName != null) booking.setRefundBankName(refundBankName);
        if (refundAccountNumber != null) booking.setRefundAccountNumber(refundAccountNumber);
        if (refundAccountName != null) booking.setRefundAccountName(refundAccountName);
        calculateRefund(booking);
        Booking saved = bookingRepository.save(booking);
        recordTransition(saved, oldStatus, BookingStatus.CANCELLED, user, reason);
        return saved;
    }

    private void recordTransition(Booking booking, BookingStatus from, BookingStatus to, User user, String reason) {
        BookingStatusTransition transition = new BookingStatusTransition(booking, from, to, user, reason);
        transitionRepository.save(transition);

        if (to != null && notificationService != null) {
            String title = "Cập nhật đặt phòng";
            String msg = "Trạng thái đặt phòng #" + booking.getId() + " đã chuyển thành " + to.name();
            NotificationType type = NotificationType.BOOKING;
            if (to == BookingStatus.PENDING_PAYMENT) {
                title = "Đặt phòng thành công";
                msg = "Yêu cầu đặt phòng #" + booking.getId() + " đã được ghi nhận. Vui lòng thanh toán.";
            } else if (to == BookingStatus.PAID) {
                title = "Thanh toán thành công";
                msg = "Thanh toán cho đặt phòng #" + booking.getId() + " đã được xác nhận.";
                type = NotificationType.PAYMENT;
                if (notificationProducer != null) {
                    NotificationEvent event = new NotificationEvent("PAYMENT_CUSTOMER", booking.getId());
                    notificationProducer.sendEmailNotification(event);
                }
            } else if (to == BookingStatus.CANCELLED) {
                title = "Đã hủy đặt phòng";
                msg = "Đặt phòng #" + booking.getId() + " đã bị hủy.";
                if (reason != null && !reason.isBlank()) {
                    msg = msg + " Lý do: " + reason;
                }
                if (notificationProducer != null) {
                    NotificationEvent event = new NotificationEvent("BOOKING_CANCELLED", booking.getId());
                    event.setExtraData(reason);
                    notificationProducer.sendEmailNotification(event);
                }
            } else if (to == BookingStatus.EXPIRED) {
                title = "Đặt phòng đã hết hạn";
                msg = "Đặt phòng #" + booking.getId()
                        + " đã hết hạn thanh toán và được hủy tự động.";
                if (notificationProducer != null) {
                    NotificationEvent event = new NotificationEvent("BOOKING_CANCELLED", booking.getId());
                    event.setExtraData("expired");
                    notificationProducer.sendEmailNotification(event);
                }
            } else if (to == BookingStatus.NO_SHOW) {
                title = "Khách không đến";
                msg = "Đặt phòng #" + booking.getId()
                        + " được đánh dấu là không đến nhận phòng.";
                if (notificationProducer != null) {
                    NotificationEvent event = new NotificationEvent("NO_SHOW", booking.getId());
                    notificationProducer.sendEmailNotification(event);
                }
            } else if (to == BookingStatus.COMPLETED) {
                title = "Đặt phòng hoàn thành";
                msg = "Đặt phòng #" + booking.getId() + " đã hoàn thành. Cảm ơn quý khách!";
            }
            notificationService.createNotification(booking.getUser(), title, msg,
                    type.name(),
                    "/account/bookings/" + booking.getId());
        }
    }

    /* ---------------- booking modification ---------------- */

    /**
     * Guest/ADMIN modification of dates and/or guest count (ADR-0009 Q3).
     * <ul>
     *   <li>{@code PENDING_PAYMENT}: fully re-priced (extra guests, weekend nights,
     *       fee/VAT) and re-validated (availability, maintenance, min/max stay).
     *       Any open checkout session for the old amount becomes stale and is
     *       replaced on the next payment attempt.</li>
     *   <li>{@code PAID}: allowed only when the total is unchanged; otherwise
     *       {@code MODIFICATION_REQUIRES_SUPPORT} — no silent price changes on
     *       money already collected.</li>
     * </ul>
     */
    @Transactional
    public Booking modifyBooking(Integer bookingId, User user, LocalDate newCheckIn, LocalDate newCheckOut, Integer newGuests) {
        Booking booking = loadForUpdateOrThrow(bookingId);
        if (!com.hsf.hotel.security.Authz.ownerOrAtLeast(user, booking.getUser().getId(),
                com.hsf.hotel.user.model.UserRole.ADMIN)) {
            throw new ForbiddenException("Bạn không có quyền sửa đơn này");
        }
        BookingStatus status = booking.getStatus();
        if (status != BookingStatus.PENDING_PAYMENT && status != BookingStatus.PAID) {
            throw new BusinessRuleException("INVALID_STATE",
                    "Chỉ có thể sửa đơn ở trạng thái: chờ thanh toán hoặc đã thanh toán");
        }
        if (status == BookingStatus.PENDING_PAYMENT && booking.getHoldExpiresAt() != null
                && booking.getHoldExpiresAt().isBefore(LocalDateTime.now())) {
            throw new BusinessRuleException("HOLD_EXPIRED", "Đơn giữ chỗ đã hết hạn, vui lòng đặt lại");
        }
        if ((newCheckIn == null) != (newCheckOut == null)) {
            throw new BusinessRuleException("INVALID_DATE", "Cần cung cấp cả ngày nhận và ngày trả phòng");
        }
        LocalDate checkIn = newCheckIn != null ? newCheckIn : booking.getCheckInDate();
        LocalDate checkOut = newCheckOut != null ? newCheckOut : booking.getCheckOutDate();
        Integer guests = newGuests != null ? newGuests : booking.getGuests();
        boolean datesChanged = !checkIn.equals(booking.getCheckInDate()) || !checkOut.equals(booking.getCheckOutDate());
        boolean guestsChanged = !java.util.Objects.equals(guests, booking.getGuests());
        if (!datesChanged && !guestsChanged) {
            return booking;
        }

        Room room = booking.getRoom();
        if (guests != null && guests < 1) {
            throw new BusinessRuleException("INVALID_GUEST_COUNT", "Số khách phải >= 1");
        }
        if (guests != null && room.getCapacity() != null && guests > room.getCapacity()) {
            throw new BusinessRuleException("GUEST_LIMIT_EXCEEDED",
                    "Số khách vượt quá sức chứa (tối đa " + room.getCapacity() + ")");
        }
        if (datesChanged) {
            validateDates(checkIn, checkOut);
            // Serialize with concurrent bookings/modifications of the same villa.
            Room lockedRoom = entityManager.find(Room.class, room.getId(), LockModeType.PESSIMISTIC_WRITE);
            if (lockedRoom != null) {
                room = lockedRoom;
            }
            LocalDate occupiedUntil = Occupancy.exclusiveEnd(checkIn, checkOut);
            List<Booking> conflicts = bookingRepository
                    .findConflictingBookingsForUpdateExcluding(room, bookingId, checkIn, occupiedUntil);
            if (!conflicts.isEmpty()) {
                throw new BusinessRuleException("ROOM_UNAVAILABLE", "Phòng đã được đặt trong khoảng thời gian mới");
            }
            if (maintenanceRepository != null
                    && !maintenanceRepository.findConflictingMaintenances(room, checkIn, occupiedUntil).isEmpty()) {
                throw new BusinessRuleException("ROOM_IN_MAINTENANCE", "Phòng đang trong lịch bảo trì vào thời gian này");
            }
            validateStayLength(room, checkIn, checkOut);
        }

        // The discount granted at booking time is kept (capped to the new subtotal).
        PricingPolicy.Quote pricing = pricingPolicy.quote(
                pricingPolicy.subtotal(room, checkIn, checkOut, guests), booking.getDiscountAmount());
        if (status == BookingStatus.PAID && booking.getTotalPrice() != null
                && pricing.total().compareTo(booking.getTotalPrice()) != 0) {
            throw new BusinessRuleException("MODIFICATION_REQUIRES_SUPPORT",
                    "Thay đổi này làm thay đổi tổng tiền của đơn đã thanh toán ("
                            + booking.getTotalPrice() + " → " + pricing.total()
                            + " VND). Vui lòng liên hệ bộ phận hỗ trợ hoặc hủy và đặt lại.");
        }

        booking.setCheckInDate(checkIn);
        booking.setCheckOutDate(checkOut);
        booking.setGuests(guests);
        booking.setSubtotalPrice(pricing.subtotal());
        booking.setDiscountAmount(pricing.discount());
        booking.setServiceFee(pricing.serviceFee());
        booking.setTaxAmount(pricing.taxAmount());
        booking.setTotalPrice(pricing.total());
        booking.setModifiedAt(LocalDateTime.now());
        Booking saved = bookingRepository.save(booking);
        recordTransition(saved, status, status, user, "Booking modified: dates/guests updated");
        log.info("Booking #{} modified by {} (total {})", bookingId, user.getUsername(), pricing.total());
        return saved;
    }

    /** ADR-0009 Q9: refund bank details are kept only 180 days after cancellation. */
    public static final int REFUND_BANK_DETAILS_RETENTION_DAYS = 180;

    @Transactional
    public int purgeExpiredRefundBankDetails() {
        int purged = bookingRepository.purgeRefundBankDetails(
                LocalDateTime.now().minusDays(REFUND_BANK_DETAILS_RETENTION_DAYS),
                com.hsf.hotel.payment.model.PaymentRefund.RefundStatus.PENDING_MANUAL);
        if (purged > 0) {
            log.info("Erased refund bank details of {} bookings cancelled more than {} days ago",
                    purged, REFUND_BANK_DETAILS_RETENTION_DAYS);
        }
        return purged;
    }

    /* ---------------- check-in / check-out ---------------- */

    @Transactional
    public Booking checkIn(Integer bookingId, User adminUser) {
        Booking booking = loadOrThrow(bookingId);
        if (booking.getStatus() != BookingStatus.PAID) {
            throw new BusinessRuleException("INVALID_STATE",
                    "Chỉ có thể nhận phòng cho đơn đã thanh toán (hiện tại: " + booking.getStatus() + ")");
        }
        if (booking.getCheckInDate().isAfter(LocalDate.now())) {
            throw new BusinessRuleException("TOO_EARLY",
                    "Chưa đến ngày nhận phòng");
        }
        BookingStatus oldStatus = booking.getStatus();
        BookingStateMachine.requireTransition(oldStatus, BookingStatus.CHECKED_IN);
        booking.setStatus(BookingStatus.CHECKED_IN);
        booking.setCheckedInAt(LocalDateTime.now());
        Booking saved = bookingRepository.save(booking);
        recordTransition(saved, oldStatus, BookingStatus.CHECKED_IN, adminUser, "Guest checked in");
        log.info("Booking #{} checked in by {}", bookingId, adminUser.getUsername());
        return saved;
    }

    @Transactional
    public Booking checkOut(Integer bookingId, User adminUser) {
        Booking booking = loadOrThrow(bookingId);
        if (booking.getStatus() != BookingStatus.CHECKED_IN) {
            throw new BusinessRuleException("INVALID_STATE",
                    "Chỉ có thể trả phòng cho đơn đã nhận phòng (hiện tại: " + booking.getStatus() + ")");
        }
        BookingStatus oldStatus = booking.getStatus();
        BookingStateMachine.requireTransition(oldStatus, BookingStatus.CHECKED_OUT);
        booking.setStatus(BookingStatus.CHECKED_OUT);
        booking.setCheckedOutAt(LocalDateTime.now());
        Booking saved = bookingRepository.save(booking);
        recordTransition(saved, oldStatus, BookingStatus.CHECKED_OUT, adminUser, "Guest checked out");
        log.info("Booking #{} checked out by {}", bookingId, adminUser.getUsername());
        return saved;
    }

    
    @Transactional
    public Booking markAsNoShow(Integer bookingId, User adminUser) {
        Booking booking = loadOrThrow(bookingId);
        if (booking.getStatus() != BookingStatus.PAID) {
            throw new BusinessRuleException("INVALID_STATE", "Chỉ có thể đánh dấu Không đến cho đơn đã thanh toán");
        }
        // The guest was expected on the check-in date; flagging no-show
        // before then does not make sense. Allow it only after the day of
        // arrival has fully passed.
        if (booking.getCheckInDate() == null
                || !LocalDate.now().isAfter(booking.getCheckInDate())) {
            throw new BusinessRuleException("TOO_EARLY",
                    "Chỉ có thể đánh dấu không đến sau ngày nhận phòng");
        }
        BookingStatus oldStatus = booking.getStatus();
        BookingStateMachine.requireTransition(oldStatus, BookingStatus.NO_SHOW);
        booking.setStatus(BookingStatus.NO_SHOW);
        Booking saved = bookingRepository.save(booking);
        recordTransition(saved, oldStatus, BookingStatus.NO_SHOW, adminUser, "Guest did not arrive");
        log.info("Booking #{} marked as No Show by {}", bookingId, adminUser.getUsername());
        return saved;
    }

    /* ---------------- timeline ---------------- */

    public List<BookingStatusTransition> getBookingTimeline(Integer bookingId) {
        Booking booking = loadOrThrow(bookingId);
        return transitionRepository.findByBookingOrderByCreatedAtAsc(booking);
    }

    /* ---------------- today operations ---------------- */

    public List<Booking> getTodayCheckIns() {
        return bookingRepository.findByCheckInDate(LocalDate.now()).stream()
                .filter(b -> b.getStatus() == BookingStatus.PAID)
                .toList();
    }

    public List<Booking> getTodayCheckOuts() {
        return bookingRepository.findByCheckOutDate(LocalDate.now()).stream()
                .filter(b -> b.getStatus() == BookingStatus.CHECKED_IN || b.getStatus() == BookingStatus.PAID)
                .toList();
    }

    /* ---------------- analytics (admin dashboard) ---------------- */

    /**
     * Returns revenue-per-day between {@code startDate} (inclusive) and
     * {@code endDate} (inclusive). Missing days are filled with zero so the
     * chart always has a contiguous timeline. Revenue is computed from
     * bookings whose status represents realised revenue
     * (PAID/CHECKED_IN/CHECKED_OUT/COMPLETED).
     */
    @Transactional(readOnly = true)
    public java.util.List<java.util.Map<String, Object>> getRevenueTimeseries(LocalDate startDate,
                                                                              LocalDate endDate) {
        if (startDate == null || endDate == null) {
            throw new BusinessRuleException("INVALID_DATE", "Thiếu startDate/endDate");
        }
        if (endDate.isBefore(startDate)) {
            throw new BusinessRuleException("INVALID_DATE", "endDate phải >= startDate");
        }
        // Cap the window so a runaway date range can't hammer the DB.
        if (ChronoUnit.DAYS.between(startDate, endDate) > 366) {
            throw new BusinessRuleException("RANGE_TOO_LARGE", "Khoảng thời gian tối đa 366 ngày");
        }
        java.util.Map<String, BigDecimal> byDay = new java.util.LinkedHashMap<>();
        for (Object[] row : bookingRepository.aggregateRevenueByDay(startDate, endDate)) {
            java.sql.Date d = (java.sql.Date) row[0];
            BigDecimal rev = (BigDecimal) row[1];
            byDay.put(d.toString(), rev != null ? rev : BigDecimal.ZERO);
        }
        java.util.List<java.util.Map<String, Object>> result = new java.util.ArrayList<>();
        LocalDate cursor = startDate;
        while (!cursor.isAfter(endDate)) {
            java.util.Map<String, Object> point = new java.util.LinkedHashMap<>();
            point.put("date", cursor.toString());
            point.put("revenue", byDay.getOrDefault(cursor.toString(), BigDecimal.ZERO));
            result.add(point);
            cursor = cursor.plusDays(1);
        }
        return result;
    }

    /**
     * Returns occupancy rate per day in [startDate, endDate]. {@code
     * occupancyRate} is the percentage (0..100) of rooms occupied on that
     * day, rounded to 1 decimal. Requires the total room count.
     */
    @Transactional(readOnly = true)
    public java.util.List<java.util.Map<String, Object>> getOccupancyTimeseries(LocalDate startDate,
                                                                               LocalDate endDate,
                                                                               int totalRooms) {
        if (startDate == null || endDate == null) {
            throw new BusinessRuleException("INVALID_DATE", "Thiếu startDate/endDate");
        }
        if (endDate.isBefore(startDate)) {
            throw new BusinessRuleException("INVALID_DATE", "endDate phải >= startDate");
        }
        if (ChronoUnit.DAYS.between(startDate, endDate) > 366) {
            throw new BusinessRuleException("RANGE_TOO_LARGE", "Khoảng thời gian tối đa 366 ngày");
        }
        if (totalRooms <= 0) {
            return java.util.List.of();
        }
        java.util.Map<String, java.util.Set<Integer>> occupiedRoomIdsByDay = new java.util.HashMap<>();
        // For each active booking overlapping the window, enumerate every day
        // it blocks and record the room id so we don't double-count a single
        // room multiple times on the same calendar day.
        java.util.List<Booking> overlapping = bookingRepository.findBookingsInDateRange(
                startDate.minusDays(1), endDate.plusDays(1));
        for (Booking b : overlapping) {
            if (!isActiveForOccupancy(b.getStatus())) continue;
            LocalDate from = b.getCheckInDate().isBefore(startDate) ? startDate : b.getCheckInDate();
            LocalDate to = b.getCheckOutDate().isAfter(endDate) ? endDate : b.getCheckOutDate();
            if (from == null || to == null || from.isAfter(to)) continue;
            LocalDate cur = from;
            while (!cur.isAfter(to)) {
                occupiedRoomIdsByDay
                        .computeIfAbsent(cur.toString(), k -> new java.util.HashSet<>())
                        .add(b.getRoom().getId());
                cur = cur.plusDays(1);
            }
        }
        java.util.List<java.util.Map<String, Object>> result = new java.util.ArrayList<>();
        LocalDate cursor = startDate;
        BigDecimal roomCount = BigDecimal.valueOf(totalRooms);
        while (!cursor.isAfter(endDate)) {
            int occupied = occupiedRoomIdsByDay
                    .getOrDefault(cursor.toString(), java.util.Set.of()).size();
            BigDecimal rate = BigDecimal.valueOf(occupied)
                    .multiply(BigDecimal.valueOf(100))
                    .divide(roomCount, 1, RoundingMode.HALF_UP);
            java.util.Map<String, Object> point = new java.util.LinkedHashMap<>();
            point.put("date", cursor.toString());
            point.put("occupiedRooms", occupied);
            point.put("totalRooms", totalRooms);
            point.put("occupancyRate", rate);
            result.add(point);
            cursor = cursor.plusDays(1);
        }
        return result;
    }

    private static boolean isActiveForOccupancy(BookingStatus status) {
        return status == BookingStatus.PENDING_PAYMENT
                || status == BookingStatus.PAID
                || status == BookingStatus.CHECKED_IN
                || status == BookingStatus.CHECKED_OUT
                || status == BookingStatus.COMPLETED;
    }

    /** Bookings with a non-zero refund — backs the admin refunds list. */
    @Transactional(readOnly = true)
    public List<Booking> getRefundedBookings() {
        return bookingRepository.findBookingsWithRefunds();
    }

    /**
     * Customer-facing dashboard summary. Aggregates one user's activity
     * without touching unrelated users' data.
     */
    @Transactional(readOnly = true)
    public java.util.Map<String, Object> getCustomerDashboard(User user, int wishlistCount, long unreadNotifications) {
        if (user == null) {
            throw new BusinessRuleException("UNAUTHORIZED", "Cần đăng nhập");
        }
        List<Booking> mine = bookingRepository.findByUserOrderByCreatedAtDesc(user);
        LocalDate today = LocalDate.now();
        int upcoming = 0;
        int current = 0;
        int completed = 0;
        int cancelled = 0;
        BigDecimal totalSpent = BigDecimal.ZERO;
        Booking nextStay = null;
        for (Booking b : mine) {
            switch (b.getStatus()) {
                case COMPLETED, CHECKED_OUT -> completed++;
                case CANCELLED, EXPIRED, NO_SHOW -> cancelled++;
                default -> {
                    if (b.getCheckOutDate() != null && b.getCheckOutDate().isBefore(today)) {
                        completed++;
                    } else if (b.getCheckInDate() != null && !b.getCheckInDate().isAfter(today)
                            && b.getCheckOutDate() != null && b.getCheckOutDate().isAfter(today)) {
                        current++;
                    } else {
                        upcoming++;
                    }
                }
            }
            if (b.getStatus() == BookingStatus.PAID
                    || b.getStatus() == BookingStatus.CHECKED_IN
                    || b.getStatus() == BookingStatus.CHECKED_OUT
                    || b.getStatus() == BookingStatus.COMPLETED) {
                if (b.getTotalPrice() != null) {
                    totalSpent = totalSpent.add(b.getTotalPrice());
                }
            }
            if (nextStay == null && b.getCheckInDate() != null
                    && !b.getCheckInDate().isBefore(today)
                    && (b.getStatus() == BookingStatus.PAID || b.getStatus() == BookingStatus.CHECKED_IN)) {
                nextStay = b;
            }
        }
        java.util.Map<String, Object> data = new java.util.LinkedHashMap<>();
        data.put("totalBookings", mine.size());
        data.put("upcomingCount", upcoming);
        data.put("currentCount", current);
        data.put("completedCount", completed);
        data.put("cancelledCount", cancelled);
        data.put("wishlistCount", wishlistCount);
        data.put("unreadNotifications", unreadNotifications);
        data.put("totalSpent", totalSpent);
        // Map inside this read-only transaction: the entity would be serialized after
        // commit and fail on its lazy room/user proxies (P0-04).
        data.put("nextStay", com.hsf.hotel.booking.dto.BookingSummaryResponse.from(nextStay));
        return data;
    }

    /* ---------------- helpers ---------------- */

    private Booking loadOrThrow(Integer id) {
        return bookingRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", id));
    }

    private Booking loadForUpdateOrThrow(Integer id) {
        return bookingRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", id));
    }

    private void validateDates(LocalDate checkIn, LocalDate checkOut) {
        if (checkIn == null || checkOut == null) {
            throw new BusinessRuleException("INVALID_DATE", "Thiếu ngày nhận/trả phòng");
        }
        if (checkIn.isBefore(LocalDate.now())) {
            throw new BusinessRuleException("INVALID_DATE", "Ngày check-in không được trước hôm nay");
        }
        if (checkOut.isBefore(checkIn)) {
            throw new BusinessRuleException("INVALID_DATE",
                    "Ngày trả phòng phải bằng hoặc sau ngày nhận phòng");
        }
    }

    private void calculateRefund(Booking booking) {
        if (booking.getTotalPrice() == null
                || booking.getTotalPrice().signum() <= 0
                || booking.getCheckInDate() == null) {
            booking.setRefundPercentage(0);
            booking.setRefundAmount(BigDecimal.ZERO);
            return;
        }
        LocalDate today = LocalDate.now();
        long daysUntilCheckIn = ChronoUnit.DAYS.between(today, booking.getCheckInDate());
        int refundPercentage = 0;
        // Once the check-in date has arrived (or passed) the stay is treated as
        // consumed — no refund is owed even if the user cancels before check-out.
        if (daysUntilCheckIn < 0) {
            refundPercentage = 0;
        } else if (daysUntilCheckIn >= FULL_REFUND_DAYS) {
            refundPercentage = FULL_REFUND_PERCENT;
        } else if (daysUntilCheckIn >= PARTIAL_REFUND_DAYS) {
            refundPercentage = PARTIAL_REFUND_PERCENT;
        }
        BigDecimal refundAmount = booking.getTotalPrice()
                .multiply(BigDecimal.valueOf(refundPercentage))
                .divide(PERCENT_DIVISOR, 0, RoundingMode.HALF_UP);
        booking.setRefundPercentage(refundPercentage);
        booking.setRefundAmount(refundAmount);
    }
}
