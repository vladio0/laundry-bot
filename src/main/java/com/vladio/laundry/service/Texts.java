package com.vladio.laundry.service;

import com.vladio.laundry.domain.Booking;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Ukrainian formatting helpers shared by the bot and notifications. */
public final class Texts {

    private static final Locale UK = Locale.forLanguageTag("uk-UA");
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("EE, dd.MM", UK);
    private static final DateTimeFormatter LONG = DateTimeFormatter.ofPattern("EEEE, d MMMM", UK);

    private Texts() {
    }

    /** "пт, 28.11" */
    public static String shortDate(LocalDate date) {
        return SHORT.format(date);
    }

    /** "пʼятниця, 28 листопада" */
    public static String longDate(LocalDate date) {
        return LONG.format(date);
    }

    /** "пт, 28.11 · 16:00–17:00" */
    public static String slot(Booking b) {
        return shortDate(b.date()) + " · " + b.timeRange();
    }

    public static String escapeHtml(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
