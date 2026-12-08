package com.hsf.hotel.config;

import org.springframework.boot.task.ThreadPoolTaskSchedulerBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * Configuration to enable Spring's scheduled task execution capability.
 *
 * <p>Scheduler is used for:
 * <ul>
 *   <li>Expiring unpaid bookings</li>
 *   <li>Auto-completing overdue bookings</li>
 *   <li>Marking no-show bookings</li>
 *   <li>Cleaning up old audit logs</li>
 * </ul>
 */
@Configuration
@EnableScheduling
public class SchedulerConfig {

    /**
     * Explicit scheduler for {@code @Scheduled} jobs. The STOMP broker (ADR-0012)
     * registers its own {@code messageBrokerTaskScheduler}, which makes Spring Boot's
     * auto-configured scheduler back off; without this bean the business jobs would
     * silently run on the broker's heartbeat threads. {@code @Scheduled} resolves the
     * bean named {@code taskScheduler} when several schedulers exist. Pool size and
     * thread names still come from {@code spring.task.scheduling.*}.
     */
    @Bean(name = "taskScheduler")
    public ThreadPoolTaskScheduler taskScheduler(ThreadPoolTaskSchedulerBuilder builder) {
        return builder.build();
    }
}
