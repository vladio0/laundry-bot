package com.vladio.laundry.payment;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.vladio.laundry.config.MonobankProperties;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

/** Thin wrapper over the Monobank personal API (https://api.monobank.ua/docs/). */
@Component
public class MonobankClient {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Jar(String id, String title, String sendId, long balance) {
        public String url() {
            return sendId == null ? "" : "https://send.monobank.ua/" + sendId;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ClientInfo(String name, List<Jar> jars) {
    }

    private final MonobankProperties props;
    private final RestClient http;

    public MonobankClient(MonobankProperties props, RestClient.Builder builder) {
        this.props = props;
        this.http = builder.baseUrl("https://api.monobank.ua").build();
    }

    /** Monobank answers with a GET to the URL first, so the server must already be reachable. */
    public void registerWebhook(String url) {
        http.post().uri("/personal/webhook")
                .header("X-Token", props.token())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("webHookUrl", url))
                .retrieve().toBodilessEntity();
    }

    /** Rate limited by Monobank to once per 60 seconds. */
    public ClientInfo clientInfo() {
        return http.get().uri("/personal/client-info")
                .header("X-Token", props.token())
                .retrieve().body(ClientInfo.class);
    }
}
