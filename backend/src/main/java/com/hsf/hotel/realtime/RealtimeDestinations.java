package com.hsf.hotel.realtime;

import java.util.Set;

/**
 * The realtime contract (ADR-0012). Clients may subscribe to these destinations
 * and nothing else; they never send application messages.
 */
public final class RealtimeDestinations {

    private RealtimeDestinations() {}

    /** STOMP-over-WebSocket endpoint, under /api so it shares the API's routing, session and edge rules. */
    public static final String ENDPOINT = "/api/v1/ws";

    /** Per-user queues, addressed with {@code convertAndSendToUser(userId, ...)}. */
    public static final String NOTIFICATIONS = "/queue/notifications";
    public static final String BOOKINGS = "/queue/bookings";

    /** What a client subscribes to for the per-user queues (user destination prefix + queue). */
    public static final String USER_PREFIX = "/user";
    public static final String USER_NOTIFICATIONS = USER_PREFIX + NOTIFICATIONS;
    public static final String USER_BOOKINGS = USER_PREFIX + BOOKINGS;

    /** Operations feed for STAFF and above: every booking lifecycle change. */
    public static final String STAFF_BOOKINGS = "/topic/staff/bookings";

    static final Set<String> USER_SUBSCRIPTIONS = Set.of(USER_NOTIFICATIONS, USER_BOOKINGS);
    static final Set<String> STAFF_SUBSCRIPTIONS = Set.of(STAFF_BOOKINGS);
}
