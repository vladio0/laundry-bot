package com.vladio.laundry.service;

import com.vladio.laundry.config.LaundryProperties;
import com.vladio.laundry.domain.BookingException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Pure time rules: which hours exist on a given day and which of them can still be booked.
 * Weekdays: the owner plugs the machine in at 16:00 and unplugs it at 24:00.
 * Weekends: the machine stays connected, so slots run from the morning.
 */
@Service
public class ScheduleService {

    /** A slot can still be booked up to this many minutes after it starts. */
    static final int LATE_BOOKING_GRACE_MINUTES = 15;

    private final LaundryProperties props;
    private final Clock clock;

    public ScheduleService(LaundryProperties props, Clock clock) {
        this.props = props;
        this.clock = clock;
    }

    public static boolean isWeekend(LocalDate date) {
        DayOfWeek d = date.getDayOfWeek();
        return d == DayOfWeek.SATURDAY || d == DayOfWeek.SUNDAY;
    }

    /** Start hours of the 1-hour slots on that date, e.g. 16..23 on a weekday. */
    public List<Integer> slotHours(LocalDate date) {
        int first = isWeekend(date) ? props.weekendFirstSlot() : props.weekdayFirstSlot();
        int last = isWeekend(date) ? props.weekendLastSlot() : props.weekdayLastSlot();
        return IntStream.rangeClosed(first, last).boxed().toList();
    }

    public LocalDate today() {
        return LocalDate.now(clock);
    }

    public LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    /** Today plus the following days, {@code daysAhead} days in total. */
    public List<LocalDate> bookableDays() {
        LocalDate today = today();
        return IntStream.range(0, props.daysAhead()).mapToObj(today::plusDays).toList();
    }

    public LocalDate lastBookableDay() {
        return today().plusDays(props.daysAhead() - 1L);
    }

    public boolean isPast(LocalDate date, int hour) {
        return !now().isBefore(date.atTime(hour, 0).plusMinutes(LATE_BOOKING_GRACE_MINUTES));
    }

    /** Throws a user-facing {@link BookingException} if the slot cannot be booked for time reasons. */
    public void requireBookable(LocalDate date, int hour) {
        if (date.isBefore(today()) || date.isAfter(lastBookableDay())) {
            throw new BookingException("Записатися можна лише на найближчі " + props.daysAhead() + " днів.");
        }
        if (!slotHours(date).contains(hour)) {
            throw new BookingException("У цей час пральня не працює.");
        }
        if (isPast(date, hour)) {
            throw new BookingException("Цей час уже минув.");
        }
    }
}
