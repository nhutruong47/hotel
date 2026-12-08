package com.hsf.hotel.user.event;

/**
 * The user's access changed (role changed, account disabled or re-enabled).
 * Long-lived connections authorised under the old access (realtime sockets) must
 * be closed so the client reconnects and is re-evaluated.
 */
public record UserAccessChangedEvent(Integer userId, String reason) {
}
