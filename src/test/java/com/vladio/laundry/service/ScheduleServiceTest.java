package com.vladio.laundry.service;

import com.vladio.laundry.config.LaundryProperties;
import com.vladio.laundry.domain.BookingException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThatNoException;

class ScheduleServiceTest {

    private static final ZoneId KYIV = ZoneId.of("Europe/Kyiv");
    // Friday 2026-11-27 17:20 Kyiv time
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 27, 17, 20);

    private final LaundryProperties props = new LaundryProperties(
            KYIV, 16, 23, 8, 23, 7, 50, 30, Set.of(1L), "", "");
    private final ScheduleService schedule = new ScheduleService(props,
            Clock.fixed(NOW.atZone(KYIV).toInstant(), KYIV));

    @Test
    void weekdaySlotsRunFrom16To23() {
        assertThat(schedule.slotHours(LocalDate.of(2026, 11, 27)))
                .containsExactly(16, 17, 18, 19, 20, 21, 22, 23);
    }

    @Test
    void weekendSlotsRunFrom8To23() {
        List<Integer> saturday = schedule.slotHours(LocalDate.of(2026, 11, 28));
        assertThat(saturday).hasSize(16).startsWith(8).endsWith(23);
        assertThat(schedule.slotHours(LocalDate.of(2026, 11, 29))).isEqualTo(saturday);
    }

    @Test
    void bookableWindowIsSevenDaysIncludingToday() {
        assertThat(schedule.bookableDays())
                .hasSize(7)
                .startsWith(LocalDate.of(2026, 11, 27))
                .endsWith(LocalDate.of(2026, 12, 3));
    }

    @Test
    void slotCanBeBookedUntil15MinutesAfterStart() {
        LocalDate today = NOW.toLocalDate();
        assertThat(schedule.isPast(today, 16)).isTrue();   // 16:00 + 15 min < 17:20
        assertThat(schedule.isPast(today, 17)).isTrue();   // 17:15 has passed
        assertThat(schedule.isPast(today, 18)).isFalse();
    }

    @Test
    void rejectsSlotsOutsideRules() {
        LocalDate today = NOW.toLocalDate();
        assertThatThrownBy(() -> schedule.requireBookable(today, 12)).isInstanceOf(BookingException.class);
        assertThatThrownBy(() -> schedule.requireBookable(today, 16)).hasMessageContaining("минув");
        assertThatThrownBy(() -> schedule.requireBookable(today.plusDays(7), 18)).hasMessageContaining("7 днів");
        assertThatThrownBy(() -> schedule.requireBookable(today.minusDays(1), 18)).isInstanceOf(BookingException.class);
        assertThatNoException().isThrownBy(() -> schedule.requireBookable(today, 23));
        assertThatNoException().isThrownBy(() -> schedule.requireBookable(LocalDate.of(2026, 11, 28), 8));
    }
}
