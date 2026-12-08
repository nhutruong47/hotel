package com.hsf.hotel.notification.event;

import com.hsf.hotel.notification.dto.NotificationResponse;

/**
 * An in-app notification was stored for {@code userId}. Published by
 * {@code NotificationService}; consumed after commit (realtime push).
 */
public record NotificationCreatedEvent(Integer userId, NotificationResponse notification) {
}
