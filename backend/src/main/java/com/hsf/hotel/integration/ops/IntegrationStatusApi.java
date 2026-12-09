package com.hsf.hotel.integration.ops;

import com.hsf.hotel.config.ApiPaths;
import com.hsf.hotel.config.ApiResponse;
import com.hsf.hotel.config.ErrorCodes;
import com.hsf.hotel.exception.ApiException;
import com.hsf.hotel.exception.ForbiddenException;
import com.hsf.hotel.integration.analytics.PostHogAnalyticsService;
import com.hsf.hotel.integration.captcha.TurnstileService;
import com.hsf.hotel.integration.common.ExternalApiAuditLog;
import com.hsf.hotel.integration.common.ExternalApiAuditLogRepository;
import com.hsf.hotel.integration.compliance.EInvoiceService;
import com.hsf.hotel.integration.compliance.EkycService;
import com.hsf.hotel.integration.email.ResendEmailClient;
import com.hsf.hotel.integration.fx.ExchangeRateService;
import com.hsf.hotel.integration.maps.MapsNearbyService;
import com.hsf.hotel.integration.messaging.SmsService;
import com.hsf.hotel.integration.messaging.ZaloZnsService;
import com.hsf.hotel.integration.oauth.OAuthTokenVerifierService;
import com.hsf.hotel.integration.payment.MomoPaymentService;
import com.hsf.hotel.integration.payment.VietQrService;
import com.hsf.hotel.integration.payment.VnPayService;
import com.hsf.hotel.integration.smartlock.SmartLockService;
import com.hsf.hotel.integration.storage.S3MediaStorageService;
import com.hsf.hotel.integration.weather.WeatherService;
import com.hsf.hotel.service.payment.StripePaymentAdapter;
import com.hsf.hotel.user.model.User;
import com.hsf.hotel.user.model.UserRole;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Admin dashboard endpoint surfacing live configuration status and audit logs of all 15+ external APIs.
 */
@com.hsf.hotel.config.ApiController
@RequestMapping(ApiPaths.V1 + "/admin/integrations")
@PreAuthorize("hasAnyRole('MANAGER','ADMIN')")
public class IntegrationStatusApi {

    private final S3MediaStorageService s3Storage;
    private final ResendEmailClient resendEmail;
    private final TurnstileService turnstile;
    private final OAuthTokenVerifierService oauth;
    private final StripePaymentAdapter stripe;
    private final VietQrService vietQr;
    private final VnPayService vnPay;
    private final MomoPaymentService momo;
    private final ZaloZnsService zalo;
    private final SmsService sms;
    private final MapsNearbyService maps;
    private final ExchangeRateService fx;
    private final PostHogAnalyticsService postHog;
    private final SmartLockService smartLock;
    private final EInvoiceService eInvoice;
    private final EkycService ekyc;
    private final WeatherService weather;
    private final OpsAlertService opsAlert;
    private final ExternalApiAuditLogRepository auditLogRepository;
    private final String sentryDsn;
    private final String geminiApiKey;

    public IntegrationStatusApi(S3MediaStorageService s3Storage,
                                ResendEmailClient resendEmail,
                                TurnstileService turnstile,
                                OAuthTokenVerifierService oauth,
                                StripePaymentAdapter stripe,
                                VietQrService vietQr,
                                VnPayService vnPay,
                                MomoPaymentService momo,
                                ZaloZnsService zalo,
                                SmsService sms,
                                MapsNearbyService maps,
                                ExchangeRateService fx,
                                PostHogAnalyticsService postHog,
                                SmartLockService smartLock,
                                EInvoiceService eInvoice,
                                EkycService ekyc,
                                WeatherService weather,
                                OpsAlertService opsAlert,
                                ExternalApiAuditLogRepository auditLogRepository,
                                @Value("${sentry.dsn:}") String sentryDsn,
                                @Value("${gemini.api.key:}") String geminiApiKey) {
        this.s3Storage = s3Storage;
        this.resendEmail = resendEmail;
        this.turnstile = turnstile;
        this.oauth = oauth;
        this.stripe = stripe;
        this.vietQr = vietQr;
        this.vnPay = vnPay;
        this.momo = momo;
        this.zalo = zalo;
        this.sms = sms;
        this.maps = maps;
        this.fx = fx;
        this.postHog = postHog;
        this.smartLock = smartLock;
        this.eInvoice = eInvoice;
        this.ekyc = ekyc;
        this.weather = weather;
        this.opsAlert = opsAlert;
        this.auditLogRepository = auditLogRepository;
        this.sentryDsn = sentryDsn;
        this.geminiApiKey = geminiApiKey;
    }

    @GetMapping("/status")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getStatus(HttpSession session) {
        requireManager(session);
        Map<String, Object> phase1 = new LinkedHashMap<>();
        phase1.put("objectStorageR2S3", s3Storage.isEnabled());
        phase1.put("resendEmailApi", resendEmail.isEnabled());
        phase1.put("cloudflareTurnstile", turnstile.isEnabled());
        phase1.put("sentryApm", sentryDsn != null && !sentryDsn.isBlank());
        phase1.put("googleOAuth", oauth.isGoogleConfigured());
        phase1.put("appleOAuth", oauth.isAppleConfigured());

        Map<String, Object> phase2 = new LinkedHashMap<>();
        phase2.put("stripe", stripe.isRealStripeEnabled());
        phase2.put("vietQrDynamic", vietQr.isConfigured());
        phase2.put("vnPay", vnPay.isConfigured());
        phase2.put("momo", momo.isConfigured());
        phase2.put("zaloZns", zalo.isEnabled());
        phase2.put("smsFallback", sms.isEnabled());
        phase2.put("mapsPlaces", maps.isConfigured());
        phase2.put("fxExchangeRates", fx.isConfigured());
        phase2.put("postHogAnalytics", postHog.isEnabled());

        Map<String, Object> phase3 = new LinkedHashMap<>();
        phase3.put("otaIcalSync", true);
        phase3.put("smartLockTtLock", smartLock.isRealProviderEnabled());
        phase3.put("eInvoiceVat", eInvoice.isRealProviderEnabled());
        phase3.put("ekycOcr", ekyc.isRealProviderEnabled());
        phase3.put("openWeatherDalat", weather.isConfigured());
        phase3.put("geminiAiConcierge", geminiApiKey != null && !geminiApiKey.isBlank());
        phase3.put("opsAlertBot", opsAlert.isEnabled());

        return ResponseEntity.ok(ApiResponse.ok(Map.of(
                "phase1ProductionCore", phase1,
                "phase2ProductVnGlobal", phase2,
                "phase3LuxuryEnterprise", phase3
        )));
    }

    @GetMapping("/audit-logs")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getAuditLogs(
            @RequestParam(required = false) String provider, HttpSession session) {
        requireManager(session);
        List<ExternalApiAuditLog> rows = (provider != null && !provider.isBlank())
                ? auditLogRepository.findTop50ByProviderOrderByCreatedAtDesc(provider.toUpperCase())
                : auditLogRepository.findTop50ByOrderByCreatedAtDesc();

        List<Map<String, Object>> dtos = rows.stream().map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.getId());
            m.put("provider", r.getProvider());
            m.put("operation", r.getOperation());
            m.put("direction", r.getDirection());
            m.put("status", r.getStatus());
            m.put("httpStatus", r.getHttpStatus());
            m.put("referenceId", r.getReferenceId());
            m.put("summary", r.getSummary());
            m.put("createdAt", r.getCreatedAt());
            return m;
        }).toList();
        return ResponseEntity.ok(ApiResponse.ok(dtos));
    }

    private static void requireManager(HttpSession session) {
        User u = (User) session.getAttribute("user");
        if (u == null) throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHORIZED, "Vui lòng đăng nhập");
        if (!u.getRoleEnum().includes(UserRole.MANAGER)) throw new ForbiddenException("Yêu cầu quyền Quản lý trở lên");
    }
}
