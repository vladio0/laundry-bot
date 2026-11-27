package com.vladio.laundry.bot;

import com.vladio.laundry.config.LaundryProperties;
import com.vladio.laundry.config.MonobankProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** When a Monobank token is set but no jar is chosen yet, sends the admins their jar list once on startup. */
@Component
@ConditionalOnProperty(value = "telegram.bot.enabled", matchIfMissing = true)
class MonobankSetupHelper {

    private final MonobankProperties mono;
    private final LaundryProperties props;
    private final AdminCommands adminCommands;
    private final LaundryBot bot;

    MonobankSetupHelper(MonobankProperties mono, LaundryProperties props, AdminCommands adminCommands, LaundryBot bot) {
        this.mono = mono;
        this.props = props;
        this.adminCommands = adminCommands;
        this.bot = bot;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void suggestJar() {
        if (mono.token().isEmpty() || !mono.jarId().isEmpty()) {
            return;
        }
        String text = "⚙️ MONO_TOKEN є, але банку ще не вибрано.\n\n" + adminCommands.monoJars();
        props.adminIds().forEach(id -> bot.send(id, text, null));
    }
}
