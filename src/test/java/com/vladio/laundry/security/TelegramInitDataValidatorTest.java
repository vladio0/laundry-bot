package com.vladio.laundry.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vladio.laundry.config.TelegramProperties;
import org.junit.jupiter.api.Test;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class TelegramInitDataValidatorTest {

    private static final String TOKEN = "123456:TEST-token";
    private static final Instant NOW = Instant.parse("2026-11-27T15:00:00Z");

    private final TelegramInitDataValidator validator = new TelegramInitDataValidator(
            new TelegramProperties(TOKEN, "test_bot"), new ObjectMapper(), Clock.fixed(NOW, ZoneOffset.UTC));

    /** Builds initData exactly like Telegram does, so the test doubles as documentation. */
    static String sign(String token, Map<String, String> fields) {
        Map<String, String> sorted = new TreeMap<>(fields);
        String dataCheck = sorted.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue())
                .collect(Collectors.joining("\n"));
        byte[] secret = TelegramInitDataValidator.hmac("WebAppData".getBytes(StandardCharsets.UTF_8),
                token.getBytes(StandardCharsets.UTF_8));
        String hash = HexFormat.of().formatHex(
                TelegramInitDataValidator.hmac(secret, dataCheck.getBytes(StandardCharsets.UTF_8)));
        return sorted.entrySet().stream()
                .map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&")) + "&hash=" + hash;
    }

    private static Map<String, String> fields(Instant authDate) {
        return Map.of(
                "auth_date", String.valueOf(authDate.getEpochSecond()),
                "query_id", "AAE123",
                "user", "{\"id\":741421451,\"first_name\":\"Влад\",\"username\":\"bbanada21\"}");
    }

    @Test
    void acceptsCorrectlySignedData() {
        var user = validator.validate(sign(TOKEN, fields(NOW.minusSeconds(60))));
        assertThat(user).isPresent();
        assertThat(user.get().id()).isEqualTo(741421451L);
        assertThat(user.get().firstName()).isEqualTo("Влад");
        assertThat(user.get().username()).isEqualTo("bbanada21");
    }

    @Test
    void rejectsDataSignedWithAnotherToken() {
        assertThat(validator.validate(sign("999:other", fields(NOW)))).isEmpty();
    }

    @Test
    void rejectsTamperedUser() {
        String data = sign(TOKEN, fields(NOW)).replace("741421451", "1");
        assertThat(validator.validate(data)).isEmpty();
    }

    @Test
    void rejectsStaleData() {
        assertThat(validator.validate(sign(TOKEN, fields(NOW.minusSeconds(2 * 24 * 3600))))).isEmpty();
    }

    @Test
    void rejectsGarbage() {
        assertThat(validator.validate(null)).isEmpty();
        assertThat(validator.validate("")).isEmpty();
        assertThat(validator.validate("user=1&hash=zz")).isEmpty();
    }
}
