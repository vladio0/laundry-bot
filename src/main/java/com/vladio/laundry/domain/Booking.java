package com.vladio.laundry.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;

public record Booking(
        long id,
        long telegramId,
        LocalDate date,
        int hour,
        BookingStatus status,
        String paymentCode,
        int priceUah,
        Instant createdAt,
        Instant paidAt
) {
    public LocalDateTime start() {
        return date.atTime(hour, 0);
    }

    /** "16:00–17:00" */
    public String timeRange() {
        return "%02d:00–%02d:00".formatted(hour, (hour + 1) % 24);
    }
}
