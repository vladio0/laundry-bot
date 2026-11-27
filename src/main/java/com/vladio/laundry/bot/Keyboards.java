package com.vladio.laundry.bot;

import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.webapp.WebAppInfo;

import java.util.ArrayList;
import java.util.List;

/** Small builder so keyboards read as data instead of nested ArrayLists. */
final class Keyboards {

    private final List<List<InlineKeyboardButton>> rows = new ArrayList<>();
    private List<InlineKeyboardButton> current = new ArrayList<>();

    static Keyboards create() {
        return new Keyboards();
    }

    static InlineKeyboardButton button(String text, String callback) {
        return InlineKeyboardButton.builder().text(text).callbackData(callback).build();
    }

    static InlineKeyboardButton webApp(String text, String url) {
        return InlineKeyboardButton.builder().text(text).webApp(new WebAppInfo(url)).build();
    }

    static InlineKeyboardButton link(String text, String url) {
        return InlineKeyboardButton.builder().text(text).url(url).build();
    }

    Keyboards add(InlineKeyboardButton button) {
        current.add(button);
        return this;
    }

    /** Adds the button, wrapping to a new row once the current one has {@code perRow} buttons. */
    Keyboards grid(InlineKeyboardButton button, int perRow) {
        if (current.size() >= perRow) {
            row();
        }
        return add(button);
    }

    Keyboards row() {
        if (!current.isEmpty()) {
            rows.add(current);
            current = new ArrayList<>();
        }
        return this;
    }

    InlineKeyboardMarkup build() {
        row();
        return new InlineKeyboardMarkup(rows);
    }
}
