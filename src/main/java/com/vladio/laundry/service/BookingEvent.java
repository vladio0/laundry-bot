package com.vladio.laundry.service;

import com.vladio.laundry.domain.AppUser;
import com.vladio.laundry.domain.Booking;

/**
 * Published after every booking state change; the bot turns these into Telegram notifications.
 *
 * @param booking the booking as it was <em>before</em> the change (so {@code status} tells whether it had been paid)
 * @param owner   the user who owns the booking
 */
public record BookingEvent(Type type, Booking booking, AppUser owner, String detail) {

    public enum Type {
        CREATED,
        PAID,
        CANCELLED_BY_USER,
        CANCELLED_BY_ADMIN,
        EXPIRED
    }
}
