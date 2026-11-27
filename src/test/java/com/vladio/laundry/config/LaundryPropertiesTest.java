package com.vladio.laundry.config;

import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class LaundryPropertiesTest {

    private static LaundryProperties props(String publicUrl, String frontendUrl) {
        return new LaundryProperties(ZoneId.of("Europe/Kyiv"), 16, 23, 8, 23, 7, 50, 30, Set.of(), publicUrl, frontendUrl);
    }

    @Test
    void servesMiniAppFromTheServerWhenNoFrontendHost() {
        var p = props("https://abc.ngrok-free.dev/", "");
        assertThat(p.miniAppLink("")).isEqualTo("https://abc.ngrok-free.dev/");
        assertThat(p.miniAppLink("#admin")).isEqualTo("https://abc.ngrok-free.dev/#admin");
        assertThat(p.frontendOrigin()).isEmpty();
    }

    @Test
    void passesApiAddressToSeparatelyHostedPage() {
        var p = props("https://abc.ngrok-free.dev", "https://vladio0.github.io/laundry-bot/");
        assertThat(p.miniAppLink("#admin"))
                .isEqualTo("https://vladio0.github.io/laundry-bot/?api=https%3A%2F%2Fabc.ngrok-free.dev#admin");
        assertThat(p.frontendOrigin()).isEqualTo("https://vladio0.github.io");
    }

    @Test
    void miniAppNeedsPublicHttpsServer() {
        assertThat(props("", "https://vladio0.github.io/laundry-bot").miniAppEnabled()).isFalse();
        assertThat(props("http://localhost:8080", "").miniAppEnabled()).isFalse();
        assertThat(props("https://abc.ngrok-free.dev", "").miniAppEnabled()).isTrue();
    }
}
