package com.vladio.laundry.bot;

import com.vladio.laundry.config.LaundryProperties;
import com.vladio.laundry.config.MonobankProperties;
import com.vladio.laundry.domain.AppUser;
import com.vladio.laundry.domain.BookingException;
import com.vladio.laundry.domain.BookingStatus;
import com.vladio.laundry.domain.SlotBlock;
import com.vladio.laundry.payment.MonobankClient;
import com.vladio.laundry.service.AdminService;
import com.vladio.laundry.service.AdminService.AdminBooking;
import com.vladio.laundry.service.BookingService;
import com.vladio.laundry.service.ScheduleService;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Set;

import static com.vladio.laundry.service.Texts.escapeHtml;
import static com.vladio.laundry.service.Texts.shortDate;

/** Text commands and notification buttons available only to admins. */
@Component
class AdminCommands {

    private static final Set<String> COMMANDS = Set.of(
            "/admin", "/today", "/week", "/block", "/unblock", "/blocks", "/ban", "/unban", "/users", "/mono_jars");

    private final AdminService admin;
    private final BookingService bookings;
    private final ScheduleService schedule;
    private final LaundryProperties props;
    private final MonobankProperties mono;
    private final MonobankClient monoClient;

    AdminCommands(AdminService admin, BookingService bookings, ScheduleService schedule,
                  LaundryProperties props, MonobankProperties mono, MonobankClient monoClient) {
        this.admin = admin;
        this.bookings = bookings;
        this.schedule = schedule;
        this.props = props;
        this.mono = mono;
        this.monoClient = monoClient;
    }

    boolean handles(String command) {
        return COMMANDS.contains(command);
    }

    boolean handlesCallback(String prefix) {
        return prefix.equals("apaid") || prefix.equals("acancel");
    }

    InlineKeyboardMarkup keyboardFor(String command) {
        if (command.equals("/admin") && props.miniAppEnabled()) {
            return Keyboards.create().add(Keyboards.webApp("🛠 Адмін-панель", props.miniAppUrl() + "/#admin")).build();
        }
        return null;
    }

    String run(String command, String text, AppUser me) {
        String[] args = text.strip().split("\\s+");
        try {
            return switch (command) {
                case "/today" -> bookingsText("Сьогодні", admin.bookings(schedule.today(), schedule.today()));
                case "/week" -> bookingsText("Найближчі " + props.daysAhead() + " днів", admin.upcomingWeek());
                case "/block" -> block(args, text);
                case "/unblock" -> {
                    admin.unblock(Long.parseLong(arg(args, 1)));
                    yield "✅ Блокування знято.";
                }
                case "/blocks" -> blocksText();
                case "/ban" -> {
                    long id = Long.parseLong(arg(args, 1));
                    if (id == me.telegramId()) {
                        throw new BookingException("Не можна заблокувати себе.");
                    }
                    yield "🚫 Заблоковано: " + escapeHtml(admin.setBanned(id, true).displayName());
                }
                case "/unban" -> "✅ Розблоковано: "
                        + escapeHtml(admin.setBanned(Long.parseLong(arg(args, 1)), false).displayName());
                case "/users" -> usersText();
                case "/mono_jars" -> monoJars();
                default -> helpText();
            };
        } catch (NumberFormatException | DateTimeParseException | ArrayIndexOutOfBoundsException e) {
            return "⚠️ Неправильний формат.\n\n" + helpText();
        } catch (BookingException e) {
            return "⚠️ " + e.getMessage();
        }
    }

    /** Buttons under the "new booking" notification. */
    String callback(String[] p, AppUser me) {
        long id = Long.parseLong(p[1]);
        try {
            return switch (p[0]) {
                case "apaid" -> bookings.markPaid(id, "manual") ? "✅ <b>Оплату підтверджено</b>"
                        : "ℹ️ Запис уже не очікує оплати.";
                case "acancel" -> {
                    bookings.cancel(id, me.telegramId(), true);
                    yield "❌ <b>Скасовано адміністратором</b>";
                }
                default -> "";
            };
        } catch (BookingException e) {
            return "ℹ️ " + e.getMessage();
        }
    }

    private String helpText() {
        return """
                🛠 <b>Команди адміністратора</b>
                /today — записи на сьогодні
                /week — записи на тиждень
                /block 2026-12-01 — закрити весь день
                /block 2026-12-01 18 ремонт — закрити слот 18:00
                /blocks — список закритих слотів
                /unblock ID — відкрити знову
                /users — користувачі
                /ban TELEGRAM_ID, /unban TELEGRAM_ID
                /mono_jars — знайти ID банки Monobank""";
    }

    private String block(String[] args, String text) {
        LocalDate date = LocalDate.parse(arg(args, 1));
        Integer hour = null;
        int reasonFrom = 2;
        if (args.length > 2 && args[2].matches("\\d{1,2}")) {
            hour = Integer.parseInt(args[2]);
            reasonFrom = 3;
        }
        String reason = args.length > reasonFrom
                ? String.join(" ", List.of(args).subList(reasonFrom, args.length)) : null;
        SlotBlock b = admin.block(date, hour, reason);
        long affected = admin.bookings(date, date).stream()
                .filter(ab -> b.covers(ab.booking().hour())).count();
        String what = hour == null ? "весь день " + shortDate(date) : shortDate(date) + " о %02d:00".formatted(hour);
        return "🔒 Закрито " + what + " (ID " + b.id() + ")"
                + (affected > 0 ? "\n⚠️ Там уже є записи: " + affected + ". Скасуй їх через /week або адмін-панель." : "");
    }

    private String blocksText() {
        List<SlotBlock> list = admin.upcomingBlocks();
        if (list.isEmpty()) {
            return "Закритих слотів немає.";
        }
        StringBuilder sb = new StringBuilder("🔒 <b>Закриті слоти</b>\n");
        for (SlotBlock b : list) {
            sb.append("\n#").append(b.id()).append(" · ").append(shortDate(b.date()))
                    .append(b.wholeDay() ? " · весь день" : " · %02d:00".formatted(b.hour()))
                    .append(b.reason() == null ? "" : " · " + escapeHtml(b.reason()));
        }
        return sb.toString();
    }

    private String bookingsText(String title, List<AdminBooking> list) {
        if (list.isEmpty()) {
            return "📭 " + title + ": записів немає.";
        }
        StringBuilder sb = new StringBuilder("📋 <b>" + title + "</b>\n");
        LocalDate lastDay = null;
        for (AdminBooking ab : list) {
            var b = ab.booking();
            if (!b.date().equals(lastDay)) {
                sb.append("\n<b>").append(shortDate(b.date())).append("</b>\n");
                lastDay = b.date();
            }
            sb.append(b.status() == BookingStatus.PAID ? "✅ " : "⏳ ").append(b.timeRange()).append(" — ")
                    .append(escapeHtml(ab.user().displayName()))
                    .append(" · <code>").append(b.paymentCode()).append("</code>\n");
        }
        return sb.toString();
    }

    private String usersText() {
        List<AppUser> list = admin.users();
        StringBuilder sb = new StringBuilder("👥 <b>Користувачі (" + list.size() + ")</b>\n");
        for (AppUser u : list) {
            sb.append('\n').append(u.banned() ? "🚫 " : "• ").append(escapeHtml(u.displayName()))
                    .append(" — <code>").append(u.telegramId()).append("</code>");
        }
        return sb.toString();
    }

    private String monoJars() {
        if (mono.token().isEmpty()) {
            return "Спершу додай MONO_TOKEN у .env (токен з https://api.monobank.ua/).";
        }
        try {
            var info = monoClient.clientInfo();
            if (info.jars() == null || info.jars().isEmpty()) {
                return "У тебе немає банок. Створи банку в застосунку Monobank.";
            }
            StringBuilder sb = new StringBuilder("🫙 <b>Твої банки</b>\nСкопіюй ID і посилання в .env (MONO_JAR_ID, MONO_JAR_URL)\n");
            for (var jar : info.jars()) {
                sb.append("\n<b>").append(escapeHtml(jar.title())).append("</b>\nID: <code>").append(jar.id())
                        .append("</code>\n").append(jar.url()).append('\n');
            }
            return sb.toString();
        } catch (RuntimeException e) {
            return "⚠️ Monobank відповів помилкою (ліміт — 1 запит на хвилину): " + escapeHtml(e.getMessage());
        }
    }

    private static String arg(String[] args, int i) {
        return args[i];
    }
}
