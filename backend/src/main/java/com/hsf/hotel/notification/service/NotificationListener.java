package com.hsf.hotel.notification.service;
import com.hsf.hotel.notification.model.Notification;
import com.hsf.hotel.common.service.EmailService;

import com.hsf.hotel.config.RabbitMQConfig;
import com.hsf.hotel.notification.dto.NotificationEvent;
import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.user.model.User;
import com.hsf.hotel.booking.repository.BookingRepository;
import com.hsf.hotel.integration.analytics.PostHogAnalyticsService;
import com.hsf.hotel.integration.messaging.ZaloZnsService;
import com.hsf.hotel.integration.ops.OpsAlertService;
import com.hsf.hotel.integration.smartlock.SmartLockService;
import com.hsf.hotel.user.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Service
public class NotificationListener {

    private static final Logger log = LoggerFactory.getLogger(NotificationListener.class);

    private final EmailService emailService;
    private final BookingRepository bookingRepository;
    private final UserRepository userRepository;
    private ZaloZnsService zaloZnsService;
    private SmartLockService smartLockService;
    private PostHogAnalyticsService postHogAnalyticsService;
    private OpsAlertService opsAlertService;

    @Autowired(required = false)
    public void setZaloZnsService(ZaloZnsService zaloZnsService) { this.zaloZnsService = zaloZnsService; }

    @Autowired(required = false)
    public void setSmartLockService(SmartLockService smartLockService) { this.smartLockService = smartLockService; }

    @Autowired(required = false)
    public void setPostHogAnalyticsService(PostHogAnalyticsService postHogAnalyticsService) { this.postHogAnalyticsService = postHogAnalyticsService; }

    @Autowired(required = false)
    public void setOpsAlertService(OpsAlertService opsAlertService) { this.opsAlertService = opsAlertService; }

    public NotificationListener(EmailService emailService, BookingRepository bookingRepository, UserRepository userRepository) {
        this.emailService = emailService;
        this.bookingRepository = bookingRepository;
        this.userRepository = userRepository;
    }

    @RabbitListener(queues = RabbitMQConfig.EMAIL_QUEUE)
    @Transactional(readOnly = true)
    public void handleEmailNotification(NotificationEvent event) {
        log.info("Received Email Notification Event: type={}, targetId={}", event.getType(), event.getTargetId());
        
        try {
            switch (event.getType()) {
                case "VERIFICATION":
                    userRepository.findById(event.getUserId()).ifPresent(user -> 
                        emailService.sendVerificationEmail(user, event.getRawToken()));
                    break;
                case "PASSWORD_RESET":
                    userRepository.findById(event.getUserId()).ifPresent(user -> 
                        emailService.sendPasswordResetEmail(user, event.getRawToken()));
                    break;
                case "NEW_BOOKING_ADMIN":
                    bookingRepository.findById(event.getTargetId()).ifPresent(booking -> 
                        emailService.sendNewBookingNotificationToAdmin(booking, event.getAdminEmail()));
                    break;
                case "BOOKING_APPROVED":
                    bookingRepository.findById(event.getTargetId()).ifPresent(emailService::sendBookingApprovedEmail);
                    break;
                case "BOOKING_REJECTED":
                    bookingRepository.findById(event.getTargetId()).ifPresent(emailService::sendBookingRejectedEmail);
                    break;
                case "BOOKING_CANCELLED":
                    bookingRepository.findById(event.getTargetId()).ifPresent(booking -> {
                        emailService.sendBookingCancelledEmail(booking, event.getExtraData());
                        if (smartLockService != null) {
                            try {
                                smartLockService.revokeForBooking(booking.getId());
                            } catch (Exception ex) {
                                log.error("SmartLock revoke failed for cancelled booking #{}: {}", booking.getId(), ex.getMessage());
                            }
                        }
                    });
                    break;
                case "PAYMENT_CUSTOMER":
                    bookingRepository.findById(event.getTargetId()).ifPresent(booking -> {
                        emailService.sendPaymentConfirmedToCustomer(booking);
                        String pin = null;
                        // Only a real lock (or sandbox mode in dev) yields a PIN worth sending.
                        if (smartLockService != null && smartLockService.isUsable()) {
                            try {
                                pin = smartLockService.provisionForBooking(booking).getPinCode();
                            } catch (Exception ex) {
                                log.warn("SmartLock auto-provision skipped for booking #{}: {}", booking.getId(), ex.getMessage());
                            }
                        }
                        if (zaloZnsService != null) {
                            zaloZnsService.sendBookingConfirmed(booking, pin);
                        }
                        if (postHogAnalyticsService != null) {
                            postHogAnalyticsService.capture(
                                    booking.getUser() != null ? String.valueOf(booking.getUser().getId()) : "guest",
                                    "BookingPaid",
                                    Map.of("bookingId", booking.getId(), "amountVnd", booking.getTotalPrice()));
                        }
                        if (opsAlertService != null) {
                            opsAlertService.sendAlert("BOOKING_PAID",
                                    "Đơn #" + booking.getId() + " đã thanh toán " + booking.getTotalPrice() + " VND",
                                    "NV-" + booking.getId());
                        }
                    });
                    break;
                case "PAYMENT_ADMIN":
                    bookingRepository.findById(event.getTargetId()).ifPresent(booking -> 
                        emailService.sendPaymentReceivedNotificationToAdmin(booking, event.getAdminEmail()));
                    break;
                case "NO_SHOW":
                    bookingRepository.findById(event.getTargetId()).ifPresent(emailService::sendNoShowNotificationEmail);
                    break;
                case "CONTACT_INQUIRY":
                    // Extra data can hold JSON or we can use another DTO, but for now we skip complex contact form or map it differently
                    log.warn("CONTACT_INQUIRY async handling not implemented yet via NotificationEvent.");
                    break;
                default:
                    log.warn("Unknown notification event type: {}", event.getType());
            }
        } catch (Exception e) {
            log.error("Error processing email notification event: {}", e.getMessage(), e);
            // Let the container reject/requeue the message. Swallowing this
            // exception acknowledges the delivery and permanently loses email.
            throw new IllegalStateException("Email notification failed", e);
        }
    }
}
