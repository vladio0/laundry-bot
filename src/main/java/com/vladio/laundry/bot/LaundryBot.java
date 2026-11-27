package com.vladio.laundry.bot;

import com.vladio.laundry.config.LaundryProperties;
import com.vladio.laundry.config.MonobankProperties;
import com.vladio.laundry.config.TelegramProperties;
import com.vladio.laundry.domain.AppUser;
import com.vladio.laundry.domain.Booking;
import com.vladio.laundry.domain.BookingException;
import com.vladio.laundry.domain.BookingStatus;
import com.vladio.laundry.service.BookingService;
import com.vladio.laundry.service.BookingService.DayView;
import com.vladio.laundry.service.BookingService.SlotState;
import com.vladio.laundry.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.bots.TelegramLongPollingBot;
import org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.api.objects.CallbackQuery;
import org.telegram.telegrambots.meta.api.objects.Message;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;

import java.time.LocalDate;
import java.util.List;

import static com.vladio.laundry.bot.Keyboards.button;
import static com.vladio.laundry.service.Texts.escapeHtml;
import static com.vladio.laundry.service.Texts.longDate;
import static com.vladio.laundry.service.Texts.shortDate;
import static com.vladio.laundry.service.Texts.slot;

/**
 * Chat interface. Booking also works here without the Mini App, so the bot stays usable
 * when the Cloudflare tunnel is down. Admin commands are delegated to {@link AdminCommands}.
 */
@Component
public class LaundryBot extends TelegramLongPollingBot {

    private static final Logger log = LoggerFactory.getLogger(LaundryBot.class);

    private final TelegramProperties telegram;
    private final LaundryProperties props;
    private final MonobankProperties mono;
    private final UserService users;
    private final BookingService bookings;
    private final AdminCommands adminCommands;

    public LaundryBot(TelegramProperties telegram, LaundryProperties props, MonobankProperties mono,
                      UserService users, BookingService bookings, AdminCommands adminCommands) {
        super(telegram.token());
        this.telegram = telegram;
        this.props = props;
        this.mono = mono;
        this.users = users;
        this.bookings = bookings;
        this.adminCommands = adminCommands;
    }

    @Override
    public String getBotUsername() {
        return telegram.username();
    }

    @Override
    public void onUpdateReceived(Update update) {
        try {
            if (update.hasCallbackQuery()) {
                onCallback(update.getCallbackQuery());
            } else if (update.hasMessage() && update.getMessage().hasText()
                    && update.getMessage().getChat().isUserChat()) {
                onText(update.getMessage());
            }
        } catch (RuntimeException e) {
            log.error("Failed to handle update {}", update.getUpdateId(), e);
        }
    }

    // ------------------------------------------------------------------ text

    private void onText(Message msg) {
        AppUser user = touch(msg.getFrom());
        long chatId = msg.getChatId();
        String text = msg.getText().strip();
        String command = text.split("\\s+", 2)[0].replaceAll("@.*$", "").toLowerCase();

        if (props.isAdmin(user.telegramId()) && adminCommands.handles(command)) {
            send(chatId, adminCommands.run(command, text, user), adminCommands.keyboardFor(command));
            return;
        }
        switch (command) {
            case "/my" -> send(chatId, myBookingsText(user), myBookingsKeyboard(user));
            case "/help" -> send(chatId, helpText(user), mainMenu());
            default -> send(chatId, greeting(user), mainMenu());
        }
    }

    // ------------------------------------------------------------- callbacks

    private void onCallback(CallbackQuery cq) {
        AppUser user = touch(cq.getFrom());
        String data = cq.getData() == null ? "" : cq.getData();
        Message msg = (Message) cq.getMessage();
        long chatId = msg.getChatId();
        int messageId = msg.getMessageId();
        String[] p = data.split(":");
        try {
            switch (p[0]) {
                case "main" -> edit(chatId, messageId, greeting(user), mainMenu());
                case "days" -> edit(chatId, messageId, "📅 <b>Обери день</b>", daysKeyboard(user));
                case "day" -> showDay(chatId, messageId, user, LocalDate.parse(p[1]));
                case "book" -> {
                    Booking b = bookings.book(user, LocalDate.parse(p[1]), Integer.parseInt(p[2]));
                    edit(chatId, messageId, bookedText(b), Keyboards.create()
                            .add(button("📋 Мої записи", "my")).add(button("🏠 Меню", "main")).build());
                }
                case "my" -> edit(chatId, messageId, myBookingsText(user), myBookingsKeyboard(user));
                case "cancel" -> {
                    Booking b = bookings.cancel(Long.parseLong(p[1]), user.telegramId(), false);
                    answer(cq, "Скасовано: " + slot(b), false);
                    edit(chatId, messageId, myBookingsText(user), myBookingsKeyboard(user));
                    return;
                }
                case "noop" -> { }
                default -> {
                    if (props.isAdmin(user.telegramId()) && adminCommands.handlesCallback(p[0])) {
                        String result = adminCommands.callback(p, user);
                        String original = msg.getText() == null ? "" : escapeHtml(msg.getText());
                        edit(chatId, messageId, original + "\n\n" + result, null);
                    }
                }
            }
            answer(cq, null, false);
        } catch (BookingException e) {
            answer(cq, e.getMessage(), true);
        }
    }

    private void showDay(long chatId, int messageId, AppUser user, LocalDate date) {
        DayView day = bookings.day(date, user.telegramId());
        Keyboards kb = Keyboards.create();
        for (var s : day.slots()) {
            switch (s.state()) {
                case FREE -> kb.grid(button(s.label(), "book:" + date + ":" + s.hour()), 4);
                case MINE -> kb.grid(button("✅ " + s.label(), "my"), 4);
                default -> { }
            }
        }
        kb.row().add(button("⬅️ Дні", "days")).add(button("🏠 Меню", "main"));
        String title = "🕒 <b>" + longDate(date) + "</b>\n";
        String body = day.freeCount() == 0 && day.slots().stream().noneMatch(s -> s.state() == SlotState.MINE)
                ? "На жаль, вільних слотів немає 😔"
                : "Обери час (слот — 1 година):";
        edit(chatId, messageId, title + body, kb.build());
    }

    // ----------------------------------------------------------------- views

    InlineKeyboardMarkup mainMenu() {
        Keyboards kb = Keyboards.create();
        if (props.miniAppEnabled()) {
            kb.add(Keyboards.webApp("🧺 Відкрити застосунок", props.miniAppUrl() + "/")).row();
        }
        return kb.add(button("📅 Записатися", "days")).add(button("📋 Мої записи", "my")).build();
    }

    private String greeting(AppUser user) {
        return "Привіт, " + escapeHtml(user.firstName()) + "! 👋\n\n"
                + "🧺 <b>Пральня 706</b>\n"
                + "Будні: " + props.weekdayFirstSlot() + ":00–" + (props.weekdayLastSlot() + 1) + ":00\n"
                + "Вихідні: " + props.weekendFirstSlot() + ":00–" + (props.weekendLastSlot() + 1) + ":00\n"
                + "Одна стірка (1 год) — <b>" + props.priceUah() + " грн</b>";
    }

    private String helpText(AppUser user) {
        String base = greeting(user) + "\n\n/start — меню\n/my — мої записи";
        return props.isAdmin(user.telegramId()) ? base + "\n/admin — команди адміністратора" : base;
    }

    private InlineKeyboardMarkup daysKeyboard(AppUser user) {
        Keyboards kb = Keyboards.create();
        for (DayView d : bookings.week(user.telegramId())) {
            String label = shortDate(d.date()) + (d.freeCount() == 0 ? " · повно" : " · " + d.freeCount());
            kb.grid(button(label, "day:" + d.date()), 2);
        }
        return kb.row().add(button("🏠 Меню", "main")).build();
    }

    String bookedText(Booking b) {
        return "✅ <b>Заброньовано:</b> " + slot(b) + "\n\n" + paymentInstructions(b);
    }

    String paymentInstructions(Booking b) {
        StringBuilder sb = new StringBuilder("💳 <b>Оплата " + b.priceUah() + " грн</b>\n");
        if (!mono.jarUrl().isEmpty()) {
            sb.append("Поповни банку: ").append(mono.jarUrl()).append('\n')
                    .append("У коментарі обовʼязково вкажи код: <code>").append(b.paymentCode()).append("</code>\n");
        } else {
            sb.append("Код запису: <code>").append(b.paymentCode()).append("</code>. Оплату підтвердить адміністратор.\n");
        }
        if (props.paymentTimeoutMinutes() > 0) {
            sb.append("⏳ Без оплати бронь зніметься через ").append(props.paymentTimeoutMinutes()).append(" хв.");
        }
        return sb.toString();
    }

    private String myBookingsText(AppUser user) {
        List<Booking> list = bookings.upcomingFor(user.telegramId());
        if (list.isEmpty()) {
            return "У тебе немає активних записів 🤷";
        }
        StringBuilder sb = new StringBuilder("📋 <b>Твої записи</b>\n");
        for (Booking b : list) {
            sb.append("\n• ").append(slot(b)).append(" — ")
                    .append(b.status() == BookingStatus.PAID ? "оплачено ✅"
                            : "очікує оплату, код <code>" + b.paymentCode() + "</code>");
        }
        return sb.append("\n\nНатисни кнопку нижче, щоб скасувати.").toString();
    }

    private InlineKeyboardMarkup myBookingsKeyboard(AppUser user) {
        Keyboards kb = Keyboards.create();
        for (Booking b : bookings.upcomingFor(user.telegramId())) {
            kb.add(button("❌ " + slot(b), "cancel:" + b.id())).row();
        }
        return kb.add(button("📅 Записатися", "days")).add(button("🏠 Меню", "main")).build();
    }

    // ------------------------------------------------------------- transport

    private AppUser touch(User from) {
        return users.touch(from.getId(), from.getUserName(), from.getFirstName());
    }

    public void send(long chatId, String html, InlineKeyboardMarkup keyboard) {
        SendMessage m = SendMessage.builder().chatId(chatId).text(html).parseMode("HTML")
                .disableWebPagePreview(true).replyMarkup(keyboard).build();
        try {
            execute(m);
        } catch (TelegramApiException e) {
            log.warn("Could not send message to {}: {}", chatId, e.getMessage());
        }
    }

    private void edit(long chatId, int messageId, String html, InlineKeyboardMarkup keyboard) {
        EditMessageText m = EditMessageText.builder().chatId(chatId).messageId(messageId).text(html)
                .parseMode("HTML").disableWebPagePreview(true).replyMarkup(keyboard).build();
        try {
            execute(m);
        } catch (TelegramApiException e) {
            if (!String.valueOf(e.getMessage()).contains("message is not modified")) {
                log.warn("Could not edit message in {}: {}", chatId, e.getMessage());
            }
        }
    }

    private void answer(CallbackQuery cq, String text, boolean alert) {
        try {
            execute(AnswerCallbackQuery.builder().callbackQueryId(cq.getId()).text(text).showAlert(alert).build());
        } catch (TelegramApiException e) {
            log.debug("answerCallbackQuery failed: {}", e.getMessage());
        }
    }
}
