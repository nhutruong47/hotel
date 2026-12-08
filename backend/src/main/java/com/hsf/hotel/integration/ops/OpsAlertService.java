package com.hsf.hotel.integration.ops;

import com.hsf.hotel.integration.common.ExternalApiAuditService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Real-time operational alerts to Telegram Bot / Slack Incoming Webhook for resort staff.
 */
@Service
public class OpsAlertService {

    private static final Logger log = LoggerFactory.getLogger(OpsAlertService.class);

    private final boolean enabled;
    private final String telegramBotToken;
    private final String telegramChatId;
    private final String slackWebhookUrl;
    private final WebClient webClient;
    private final ExternalApiAuditService auditService;
    /**
     * Alerts are fire-and-forget on their own daemon thread: callers (payment IPNs)
     * hold row locks, and the app has no @EnableAsync, so @Async would run inline.
     */
    private final ExecutorService sender = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ops-alert-sender");
        t.setDaemon(true);
        return t;
    });

    public OpsAlertService(
            @Value("${app.ops.alerts.enabled:false}") boolean enabled,
            @Value("${app.ops.telegram.bot-token:}") String telegramBotToken,
            @Value("${app.ops.telegram.chat-id:}") String telegramChatId,
            @Value("${app.ops.slack.webhook-url:}") String slackWebhookUrl,
            ExternalApiAuditService auditService) {
        this.telegramBotToken = telegramBotToken;
        this.telegramChatId = telegramChatId;
        this.slackWebhookUrl = slackWebhookUrl;
        this.enabled = enabled && (isTelegramConfigured() || isSlackConfigured());
        this.webClient = WebClient.builder().build();
        this.auditService = auditService;
    }

    public boolean isTelegramConfigured() {
        return telegramBotToken != null && !telegramBotToken.isBlank()
                && telegramChatId != null && !telegramChatId.isBlank();
    }

    public boolean isSlackConfigured() {
        return slackWebhookUrl != null && !slackWebhookUrl.isBlank();
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void sendAlert(String category, String message, String referenceId) {
        String formatted = String.format("[%s] %s", category, message);
        if (!enabled) {
            log.info("[OPS ALERT DEMO] {}", formatted);
            return;
        }
        sender.execute(() -> deliver(category, message, referenceId, formatted));
    }

    private void deliver(String category, String message, String referenceId, String formatted) {
        if (isTelegramConfigured()) {
            try {
                webClient.post()
                        .uri("https://api.telegram.org/bot" + telegramBotToken + "/sendMessage")
                        .contentType(MediaType.APPLICATION_JSON)
                        .bodyValue(Map.of("chat_id", telegramChatId, "text", formatted))
                        .retrieve()
                        .toBodilessEntity()
                        .timeout(Duration.ofSeconds(6))
                        .block();
                auditService.record("TELEGRAM", "ops_alert:" + category, "OUTBOUND", "SUCCESS", 200, referenceId, message);
            } catch (Exception e) {
                log.warn("Telegram alert failed: {}", e.getMessage());
            }
        }
        if (isSlackConfigured()) {
            try {
                webClient.post()
                        .uri(slackWebhookUrl)
                        .contentType(MediaType.APPLICATION_JSON)
                        .bodyValue(Map.of("text", formatted))
                        .retrieve()
                        .toBodilessEntity()
                        .timeout(Duration.ofSeconds(6))
                        .block();
                auditService.record("SLACK", "ops_alert:" + category, "OUTBOUND", "SUCCESS", 200, referenceId, message);
            } catch (Exception e) {
                log.warn("Slack alert failed: {}", e.getMessage());
            }
        }
    }
}
