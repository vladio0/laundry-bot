package com.vladio.laundry.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("telegram.bot")
public record TelegramProperties(String token, String username) {
}
