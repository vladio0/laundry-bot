package com.vladio.laundry.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.ZoneId;
import java.util.Set;

/** Business rules of the laundry, bound from {@code laundry.*} properties. */
@ConfigurationProperties("laundry")
public record LaundryProperties(
        ZoneId timezone,
        int weekdayFirstSlot,
        int weekdayLastSlot,
        int weekendFirstSlot,
        int weekendLastSlot,
        int daysAhead,
        int priceUah,
        int paymentTimeoutMinutes,
        Set<Long> adminIds,
        String miniAppUrl
) {
    public LaundryProperties {
        adminIds = adminIds == null ? Set.of() : Set.copyOf(adminIds);
        miniAppUrl = miniAppUrl == null ? "" : miniAppUrl.strip().replaceAll("/+$", "");
    }

    public boolean isAdmin(long telegramId) {
        return adminIds.contains(telegramId);
    }

    public boolean miniAppEnabled() {
        return miniAppUrl.startsWith("https://");
    }
}
