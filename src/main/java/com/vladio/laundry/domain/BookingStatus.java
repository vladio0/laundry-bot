package com.vladio.laundry.domain;

public enum BookingStatus {
    /** Slot is held, waiting for the 50 UAH payment. */
    PENDING_PAYMENT,
    PAID,
    CANCELLED,
    /** Released automatically because it was not paid in time. */
    EXPIRED;

    public boolean isLive() {
        return this == PENDING_PAYMENT || this == PAID;
    }
}
