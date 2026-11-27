package com.vladio.laundry.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.util.Set;

/**
 * Business rules of the laundry, bound from {@code laundry.*} properties.
 *
 * @param publicUrl   public HTTPS address of this server (the tunnel); used for the API and the Monobank webhook
 * @param frontendUrl optional separate host of the Mini App page (GitHub Pages). Empty = the server serves the page itself
 */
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
        String publicUrl,
        String frontendUrl
) {
    public LaundryProperties {
        adminIds = adminIds == null ? Set.of() : Set.copyOf(adminIds);
        publicUrl = trimUrl(publicUrl);
        frontendUrl = trimUrl(frontendUrl);
    }

    public boolean isAdmin(long telegramId) {
        return adminIds.contains(telegramId);
    }

    /** The server is reachable from the internet, so the Mini App and webhooks can work. */
    public boolean publicUrlEnabled() {
        return publicUrl.startsWith("https://");
    }

    public boolean miniAppEnabled() {
        return publicUrlEnabled();
    }

    /**
     * Address opened by the bot's Mini App buttons. When the page is hosted separately, the current
     * API address is passed as {@code ?api=} because the tunnel URL may change between runs.
     *
     * @param fragment e.g. "" or "#admin"
     */
    public String miniAppLink(String fragment) {
        if (frontendUrl.isEmpty()) {
            return publicUrl + "/" + fragment;
        }
        return frontendUrl + "/?api=" + URLEncoder.encode(publicUrl, StandardCharsets.UTF_8) + fragment;
    }

    /** Origin allowed to call the API cross-site, or empty when the page is served by this server. */
    public String frontendOrigin() {
        if (frontendUrl.isEmpty()) {
            return "";
        }
        URI uri = URI.create(frontendUrl);
        return uri.getScheme() + "://" + uri.getAuthority();
    }

    private static String trimUrl(String url) {
        return url == null ? "" : url.strip().replaceAll("/+$", "");
    }
}
