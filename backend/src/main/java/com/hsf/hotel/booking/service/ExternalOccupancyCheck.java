package com.hsf.hotel.booking.service;

import java.time.LocalDate;

/**
 * Extra source of "this villa is taken" that the booking engine must respect,
 * contributed by other modules (OTA iCal blocks, ADR-0013) without the booking
 * module depending on them.
 */
public interface ExternalOccupancyCheck {

    /** True when the room is occupied for any night in {@code [checkIn, exclusiveEnd)}. */
    boolean isOccupied(Integer roomId, LocalDate checkIn, LocalDate exclusiveEnd);
}
