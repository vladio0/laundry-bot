package com.vladio.laundry.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vladio.laundry.config.TelegramProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Verifies the {@code initData} string Telegram hands to a Mini App, as described in
 * https://core.telegram.org/bots/webapps#validating-data-received-via-the-mini-app
 */
@Component
public class TelegramInitDataValidator {

    public record TelegramUser(long id, String firstName, String username) {
    }

    static final Duration MAX_AGE = Duration.ofDays(1);

    private final byte[] secretKey;
    private final ObjectMapper json;
    private final Clock clock;

    public TelegramInitDataValidator(TelegramProperties telegram, ObjectMapper json, Clock clock) {
        this.secretKey = hmac("WebAppData".getBytes(StandardCharsets.UTF_8),
                telegram.token().getBytes(StandardCharsets.UTF_8));
        this.json = json;
        this.clock = clock;
    }

    public Optional<TelegramUser> validate(String initData) {
        if (initData == null || initData.isBlank()) {
            return Optional.empty();
        }
        Map<String, String> fields = new TreeMap<>();
        for (String pair : initData.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                fields.put(pair.substring(0, eq), URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
            }
        }
        String hash = fields.remove("hash");
        if (hash == null) {
            return Optional.empty();
        }
        String dataCheckString = fields.entrySet().stream()
                .map(e -> e.getKey() + "=" + e.getValue())
                .collect(Collectors.joining("\n"));
        byte[] expected = hmac(secretKey, dataCheckString.getBytes(StandardCharsets.UTF_8));
        byte[] actual;
        try {
            actual = HexFormat.of().parseHex(hash);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        if (!MessageDigest.isEqual(expected, actual)) {
            return Optional.empty();
        }
        try {
            long authDate = Long.parseLong(fields.getOrDefault("auth_date", "0"));
            if (Instant.ofEpochSecond(authDate).plus(MAX_AGE).isBefore(clock.instant())) {
                return Optional.empty();
            }
            JsonNode user = json.readTree(fields.getOrDefault("user", "{}"));
            if (!user.hasNonNull("id")) {
                return Optional.empty();
            }
            return Optional.of(new TelegramUser(user.get("id").asLong(),
                    user.path("first_name").asText(null), user.path("username").asText(null)));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    static byte[] hmac(byte[] key, byte[] message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(message);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
