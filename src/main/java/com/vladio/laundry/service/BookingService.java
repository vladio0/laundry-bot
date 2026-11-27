package com.vladio.laundry.service;

import com.vladio.laundry.config.LaundryProperties;
import com.vladio.laundry.domain.AppUser;
import com.vladio.laundry.domain.Booking;
import com.vladio.laundry.domain.BookingException;
import com.vladio.laundry.domain.BookingStatus;
import com.vladio.laundry.domain.SlotBlock;
import com.vladio.laundry.repository.BookingRepository;
import com.vladio.laundry.repository.SlotBlockRepository;
import com.vladio.laundry.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingService.class);
    /** No 0/O, 1/I/L — the code is typed by hand into a bank comment. */
    private static final String CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    public enum SlotState { FREE, MINE, TAKEN, BLOCKED, PAST }

    public record SlotView(int hour, String label, SlotState state, Long bookingId, BookingStatus status) {
    }

    public record DayView(LocalDate date, boolean weekend, int freeCount, List<SlotView> slots) {
    }

    private final BookingRepository bookings;
    private final SlotBlockRepository blocks;
    private final UserRepository users;
    private final ScheduleService schedule;
    private final LaundryProperties props;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public BookingService(BookingRepository bookings, SlotBlockRepository blocks, UserRepository users,
                          ScheduleService schedule, LaundryProperties props,
                          ApplicationEventPublisher events, Clock clock) {
        this.bookings = bookings;
        this.blocks = blocks;
        this.users = users;
        this.schedule = schedule;
        this.props = props;
        this.events = events;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- reads

    /** All bookable days with their slots, as seen by {@code viewerId}. */
    public List<DayView> week(long viewerId) {
        List<LocalDate> days = schedule.bookableDays();
        LocalDate from = days.getFirst();
        LocalDate to = days.getLast();
        Map<LocalDate, List<Booking>> byDay = bookings.findLiveBetween(from, to).stream()
                .collect(Collectors.groupingBy(Booking::date));
        Map<LocalDate, List<SlotBlock>> blocksByDay = blocks.findBetween(from, to).stream()
                .collect(Collectors.groupingBy(SlotBlock::date));
        return days.stream()
                .map(d -> buildDay(d, viewerId, byDay.getOrDefault(d, List.of()), blocksByDay.getOrDefault(d, List.of())))
                .toList();
    }

    public DayView day(LocalDate date, long viewerId) {
        return buildDay(date, viewerId, bookings.findLiveBetween(date, date), blocks.findBetween(date, date));
    }

    private DayView buildDay(LocalDate date, long viewerId, List<Booking> dayBookings, List<SlotBlock> dayBlocks) {
        Map<Integer, Booking> byHour = dayBookings.stream()
                .collect(Collectors.toMap(Booking::hour, Function.identity(), (a, b) -> a));
        List<SlotView> slots = new ArrayList<>();
        int free = 0;
        for (int hour : schedule.slotHours(date)) {
            Booking b = byHour.get(hour);
            SlotState state;
            if (b != null && b.telegramId() == viewerId) {
                state = SlotState.MINE;
            } else if (b != null) {
                state = SlotState.TAKEN;
            } else if (dayBlocks.stream().anyMatch(bl -> bl.covers(hour))) {
                state = SlotState.BLOCKED;
            } else if (schedule.isPast(date, hour)) {
                state = SlotState.PAST;
            } else {
                state = SlotState.FREE;
                free++;
            }
            boolean mine = state == SlotState.MINE;
            slots.add(new SlotView(hour, "%02d:00".formatted(hour), state,
                    mine ? b.id() : null, mine ? b.status() : null));
        }
        return new DayView(date, ScheduleService.isWeekend(date), free, slots);
    }

    public List<Booking> upcomingFor(long telegramId) {
        var now = schedule.now();
        return bookings.findLiveForUserFrom(telegramId, now.toLocalDate()).stream()
                .filter(b -> now.isBefore(b.start().plusHours(1)))
                .toList();
    }

    public List<Booking> liveBetween(LocalDate from, LocalDate to) {
        return bookings.findLiveBetween(from, to);
    }

    // ---------------------------------------------------------------- writes

    @Transactional
    public Booking book(AppUser user, LocalDate date, int hour) {
        if (user.banned()) {
            throw new BookingException("Твій акаунт заблоковано адміністратором.");
        }
        schedule.requireBookable(date, hour);
        if (blocks.findBetween(date, date).stream().anyMatch(b -> b.covers(hour))) {
            throw new BookingException("Цей час закрито адміністратором.");
        }
        Booking booking;
        try {
            booking = bookings.insert(user.telegramId(), date, hour, newPaymentCode(), props.priceUah());
        } catch (DuplicateKeyException e) {
            throw new BookingException("Цей час щойно зайняли. Обери інший.");
        }
        log.info("Booking #{} created by {} for {} {}", booking.id(), user.telegramId(), date, hour);
        events.publishEvent(new BookingEvent(BookingEvent.Type.CREATED, booking, user, null));
        return booking;
    }

    @Transactional
    public Booking cancel(long bookingId, long actorId, boolean asAdmin) {
        Booking b = bookings.find(bookingId).orElseThrow(() -> new BookingException("Запис не знайдено."));
        if (!asAdmin && b.telegramId() != actorId) {
            throw new BookingException("Це не твій запис.");
        }
        if (!b.status().isLive() || !bookings.transition(b.id(), b.status(), BookingStatus.CANCELLED, null)) {
            throw new BookingException("Запис уже скасовано.");
        }
        boolean byOwner = b.telegramId() == actorId;
        log.info("Booking #{} cancelled by {}{}", b.id(), actorId, byOwner ? "" : " (admin)");
        events.publishEvent(new BookingEvent(
                byOwner ? BookingEvent.Type.CANCELLED_BY_USER : BookingEvent.Type.CANCELLED_BY_ADMIN,
                b, owner(b), null));
        return b;
    }

    /** Marks a pending booking as paid. Returns false if it was not pending (already paid/cancelled). */
    @Transactional
    public boolean markPaid(long bookingId, String paymentRef) {
        Booking b = bookings.find(bookingId).orElseThrow(() -> new BookingException("Запис не знайдено."));
        if (!bookings.transition(b.id(), BookingStatus.PENDING_PAYMENT, BookingStatus.PAID, paymentRef)) {
            return false;
        }
        log.info("Booking #{} marked paid ({})", b.id(), paymentRef);
        events.publishEvent(new BookingEvent(BookingEvent.Type.PAID, b, owner(b), paymentRef));
        return true;
    }

    /** Releases slots whose owners did not pay within the configured timeout. */
    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    @Transactional
    public void expireUnpaid() {
        if (props.paymentTimeoutMinutes() <= 0) {
            return;
        }
        var cutoff = clock.instant().minus(Duration.ofMinutes(props.paymentTimeoutMinutes()));
        for (Booking b : bookings.findPendingCreatedBefore(cutoff)) {
            if (bookings.transition(b.id(), BookingStatus.PENDING_PAYMENT, BookingStatus.EXPIRED, null)) {
                log.info("Booking #{} expired (unpaid)", b.id());
                events.publishEvent(new BookingEvent(BookingEvent.Type.EXPIRED, b, owner(b), null));
            }
        }
    }

    private AppUser owner(Booking b) {
        return users.find(b.telegramId()).orElse(new AppUser(b.telegramId(), null, null, false));
    }

    static String newPaymentCode() {
        StringBuilder sb = new StringBuilder("L");
        for (int i = 0; i < 5; i++) {
            sb.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
        }
        return sb.toString();
    }
}
