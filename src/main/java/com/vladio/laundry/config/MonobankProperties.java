package com.vladio.laundry.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Monobank personal API settings, bound from {@code monobank.*} properties. */
@ConfigurationProperties("monobank")
public record MonobankProperties(String token, String jarId, String jarUrl, String webhookSecret) {

    public MonobankProperties {
        token = blankToEmpty(token);
        jarId = blankToEmpty(jarId);
        jarUrl = blankToEmpty(jarUrl);
        webhookSecret = blankToEmpty(webhookSecret);
    }

    public boolean webhookEnabled() {
        return !token.isEmpty() && !webhookSecret.isEmpty();
    }

    private static String blankToEmpty(String s) {
        return s == null ? "" : s.strip();
    }
}
