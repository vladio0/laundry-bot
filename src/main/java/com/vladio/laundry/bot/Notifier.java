package com.vladio.laundry.bot;

import com.vladio.laundry.config.LaundryProperties;
import com.vladio.laundry.domain.Booking;
import com.vladio.laundry.domain.BookingStatus;
import com.vladio.laundry.payment.PaymentService.UnmatchedPaymentEvent;
import com.vladio.laundry.service.BookingEvent;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;

import static com.vladio.laundry.bot.Keyboards.button;
import static com.vladio.laundry.service.Texts.escapeHtml;
import static com.vladio.laundry.service.Texts.slot;

/** Turns domain events into Telegram messages for the booking owner and the admins. Runs after commit. */
@Component
class Notifier {

    private final LaundryBot bot;
    private final LaundryProperties props;

    Notifier(LaundryBot bot, LaundryProperties props) {
        this.bot = bot;
        this.props = props;
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void on(BookingEvent e) {
        Booking b = e.booking();
        long owner = b.telegramId();
        String who = escapeHtml(e.owner().displayName());
        boolean wasPaid = b.status() == BookingStatus.PAID;

        switch (e.type()) {
            // The owner already sees the payment details in the bot/Mini App reply.
            case CREATED -> toAdmins("🆕 <b>Новий запис</b>\n" + slot(b) + "\n👤 " + who
                            + "\n💳 Код <code>" + b.paymentCode() + "</code> · очікує " + b.priceUah() + " грн",
                    Keyboards.create()
                            .add(button("✅ Оплачено", "apaid:" + b.id()))
                            .add(button("❌ Скасувати", "acancel:" + b.id())).build());
            case PAID -> {
                bot.send(owner, "💚 Оплату отримано! Чекаємо тебе " + slot(b) + ".", null);
                toAdmins("💰 <b>Оплачено</b> " + slot(b) + "\n👤 " + who
                        + (e.detail() != null && e.detail().startsWith("mono:") ? "\nАвтоматично через Monobank" : ""), null);
            }
            case CANCELLED_BY_USER -> toAdmins("🗑 <b>Скасовано користувачем</b>\n" + slot(b) + "\n👤 " + who
                    + (wasPaid ? "\n⚠️ Запис був оплачений — поверни " + b.priceUah() + " грн." : ""), null);
            case CANCELLED_BY_ADMIN -> bot.send(owner, "❌ Адміністратор скасував твій запис " + slot(b) + "."
                    + (wasPaid ? "\nГроші за оплату буде повернено." : ""), bot.mainMenu());
            case EXPIRED -> {
                bot.send(owner, "⌛ Бронь " + slot(b) + " знято: оплату не отримано за "
                        + props.paymentTimeoutMinutes() + " хв. Якщо ти вже оплатив — напиши адміністратору.", bot.mainMenu());
                toAdmins("⌛ Бронь знято без оплати: " + slot(b) + " · " + who, null);
            }
        }
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void on(UnmatchedPaymentEvent e) {
        toAdmins("❓ <b>Надходження без запису</b>\nСума: " + e.amountUah() + " грн\nКоментар: "
                + escapeHtml(e.comment().isEmpty() ? "—" : e.comment()) + "\nПричина: " + escapeHtml(e.reason())
                + "\nПідтверди оплату вручну через /week або адмін-панель.", null);
    }

    private void toAdmins(String html, InlineKeyboardMarkup keyboard) {
        props.adminIds().forEach(id -> bot.send(id, html, keyboard));
    }
}
