package com.vladio.laundry.payment;

import com.vladio.laundry.config.LaundryProperties;
import com.vladio.laundry.config.MonobankProperties;
import com.vladio.laundry.domain.Booking;
import com.vladio.laundry.domain.BookingStatus;
import com.vladio.laundry.repository.BookingRepository;
import com.vladio.laundry.repository.PaymentRepository;
import com.vladio.laundry.service.BookingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Matches incoming Monobank jar top-ups to bookings by the payment code the user puts in the comment.
 * Anything that cannot be matched is forwarded to the admin to resolve by hand.
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    static final Pattern CODE = Pattern.compile("\\bL[A-HJ-KM-NP-Z2-9]{5}\\b");

    /** Sent to the admin when money arrived but no booking could be marked paid. */
    public record UnmatchedPaymentEvent(BigDecimal amountUah, String comment, String reason) {
    }

    public record IncomingPayment(String statementId, String account, long amountKopecks, String comment,
                                  String description) {
    }

    private final MonobankProperties mono;
    private final LaundryProperties props;
    private final PaymentRepository payments;
    private final BookingRepository bookings;
    private final BookingService bookingService;
    private final ApplicationEventPublisher events;

    public PaymentService(MonobankProperties mono, LaundryProperties props, PaymentRepository payments,
                          BookingRepository bookings, BookingService bookingService,
                          ApplicationEventPublisher events) {
        this.mono = mono;
        this.props = props;
        this.payments = payments;
        this.bookings = bookings;
        this.bookingService = bookingService;
        this.events = events;
    }

    @Transactional
    public void handle(IncomingPayment p) {
        if (p.amountKopecks() <= 0) {
            return; // outgoing transfer, not a payment to us
        }
        if (!mono.jarId().isEmpty() && !mono.jarId().equals(p.account())) {
            return; // money on another card/jar – not ours to interpret
        }
        BigDecimal amount = BigDecimal.valueOf(p.amountKopecks()).movePointLeft(2);
        String text = (nullToEmpty(p.comment()) + " " + nullToEmpty(p.description())).strip();
        if (!payments.recordIfNew(p.statementId(), p.account(), amount, text)) {
            return; // Monobank retry of something we already handled
        }

        Optional<String> code = extractCode(text);
        if (code.isEmpty()) {
            unmatched(amount, text, "у коментарі немає коду запису");
            return;
        }
        Optional<Booking> booking = bookings.findLiveByPaymentCode(code.get());
        if (booking.isEmpty()) {
            unmatched(amount, text, "запис з кодом " + code.get() + " не знайдено або вже скасовано");
            return;
        }
        Booking b = booking.get();
        if (b.status() == BookingStatus.PAID) {
            unmatched(amount, text, "запис " + code.get() + " вже оплачено — можливо, подвійна оплата");
            return;
        }
        if (p.amountKopecks() < b.priceUah() * 100L) {
            unmatched(amount, text, "сума менша за " + b.priceUah() + " грн для " + code.get());
            return;
        }
        payments.linkBooking(p.statementId(), b.id());
        bookingService.markPaid(b.id(), "mono:" + p.statementId());
        log.info("Payment {} matched booking #{}", p.statementId(), b.id());
    }

    static Optional<String> extractCode(String text) {
        Matcher m = CODE.matcher(text.toUpperCase(Locale.ROOT));
        return m.find() ? Optional.of(m.group()) : Optional.empty();
    }

    private void unmatched(BigDecimal amount, String text, String reason) {
        log.warn("Unmatched payment {} UAH '{}': {}", amount, text, reason);
        events.publishEvent(new UnmatchedPaymentEvent(amount, text, reason));
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    public int priceUah() {
        return props.priceUah();
    }
}
