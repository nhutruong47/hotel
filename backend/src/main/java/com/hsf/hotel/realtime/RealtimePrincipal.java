package com.hsf.hotel.realtime;

import com.hsf.hotel.user.model.UserRole;

import java.security.Principal;

/**
 * Identity of a realtime connection, fixed at handshake time from the HTTP session.
 * The name is the user id, so services can address a user with
 * {@code convertAndSendToUser(String.valueOf(userId), ...)} without a username lookup.
 * The role is only a hint: subscriptions re-check the current role in the database.
 */
public record RealtimePrincipal(Integer userId, String username, UserRole role) implements Principal {

    @Override
    public String getName() {
        return String.valueOf(userId);
    }
}
