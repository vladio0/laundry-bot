package com.vladio.laundry.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.vladio.laundry.config.LaundryProperties;
import com.vladio.laundry.config.MonobankProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Receives Monobank personal-API webhooks. The URL contains a random secret because the personal
 * API does not sign its requests.
 */
@RestController
public class MonobankWebhookController {

    private static final Logger log = LoggerFactory.getLogger(MonobankWebhookController.class);

    private final MonobankProperties mono;
    private final LaundryProperties props;
    private final MonobankClient client;
    private final PaymentService payments;

    public MonobankWebhookController(MonobankProperties mono, LaundryProperties props,
                                     MonobankClient client, PaymentService payments) {
        this.mono = mono;
        this.props = props;
        this.client = client;
        this.payments = payments;
    }

    /** Monobank checks the URL with a GET before accepting it. */
    @GetMapping("/api/monobank/{secret}")
    public ResponseEntity<Void> verify(@PathVariable String secret) {
        return secretMatches(secret) ? ResponseEntity.ok().build() : ResponseEntity.notFound().build();
    }

    @PostMapping("/api/monobank/{secret}")
    public ResponseEntity<Void> receive(@PathVariable String secret, @RequestBody JsonNode body) {
        if (!secretMatches(secret)) {
            return ResponseEntity.notFound().build();
        }
        if (!"StatementItem".equals(body.path("type").asText())) {
            return ResponseEntity.ok().build();
        }
        JsonNode data = body.path("data");
        JsonNode item = data.path("statementItem");
        try {
            payments.handle(new PaymentService.IncomingPayment(
                    item.path("id").asText(),
                    data.path("account").asText(),
                    item.path("amount").asLong(),
                    item.path("comment").asText(null),
                    item.path("description").asText(null)));
        } catch (RuntimeException e) {
            // Always answer 200: Monobank disables webhooks that keep failing.
            log.error("Failed to process Monobank statement item {}", item.path("id").asText(), e);
        }
        return ResponseEntity.ok().build();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void registerOnStartup() {
        if (!mono.webhookEnabled()) {
            log.info("Monobank webhook disabled (MONO_TOKEN not set) – payments are confirmed by the admin");
            return;
        }
        if (!props.miniAppEnabled()) {
            log.warn("MONO_TOKEN is set but MINIAPP_URL (public https URL) is not – cannot register webhook");
            return;
        }
        String url = props.miniAppUrl() + "/api/monobank/" + mono.webhookSecret();
        try {
            client.registerWebhook(url);
            log.info("Monobank webhook registered at {}/api/monobank/***", props.miniAppUrl());
        } catch (RuntimeException e) {
            log.error("Could not register Monobank webhook: {}", e.getMessage());
        }
    }

    private boolean secretMatches(String candidate) {
        return mono.webhookEnabled() && MessageDigest.isEqual(
                mono.webhookSecret().getBytes(StandardCharsets.UTF_8),
                candidate.getBytes(StandardCharsets.UTF_8));
    }
}
