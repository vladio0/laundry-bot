package com.vladio.laundry.service;

import com.vladio.laundry.domain.AppUser;
import com.vladio.laundry.domain.Booking;
import com.vladio.laundry.domain.BookingException;
import com.vladio.laundry.domain.SlotBlock;
import com.vladio.laundry.repository.SlotBlockRepository;
import com.vladio.laundry.repository.UserRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Owner-only operations: overview, closing slots/days, bans. Callers must check admin rights first. */
@Service
public class AdminService {

    public record AdminBooking(Booking booking, AppUser user) {
    }

    private final BookingService bookingService;
    private final SlotBlockRepository blocks;
    private final UserRepository users;
    private final ScheduleService schedule;

    public AdminService(BookingService bookingService, SlotBlockRepository blocks,
                        UserRepository users, ScheduleService schedule) {
        this.bookingService = bookingService;
        this.blocks = blocks;
        this.users = users;
        this.schedule = schedule;
    }

    public List<AdminBooking> bookings(LocalDate from, LocalDate to) {
        Map<Long, AppUser> byId = users.findAll().stream()
                .collect(Collectors.toMap(AppUser::telegramId, Function.identity()));
        return bookingService.liveBetween(from, to).stream()
                .map(b -> new AdminBooking(b, byId.getOrDefault(b.telegramId(),
                        new AppUser(b.telegramId(), null, null, false))))
                .toList();
    }

    public List<AdminBooking> upcomingWeek() {
        return bookings(schedule.today(), schedule.lastBookableDay());
    }

    public List<SlotBlock> upcomingBlocks() {
        return blocks.findBetween(schedule.today(), schedule.today().plusYears(1));
    }

    /**
     * Closes a whole day ({@code hour == null}) or one slot. Live bookings inside it are not
     * cancelled automatically, so the admin decides whether to cancel and refund them.
     */
    public SlotBlock block(LocalDate date, Integer hour, String reason) {
        if (date.isBefore(schedule.today())) {
            throw new BookingException("Не можна закрити минулу дату.");
        }
        if (hour != null && !schedule.slotHours(date).contains(hour)) {
            throw new BookingException("Такого слоту в цей день немає.");
        }
        String r = reason == null || reason.isBlank() ? null : reason.strip();
        return blocks.insert(date, hour, r == null ? null : r.substring(0, Math.min(r.length(), 200)));
    }

    public void unblock(long blockId) {
        if (!blocks.delete(blockId)) {
            throw new BookingException("Блокування не знайдено.");
        }
    }

    public List<AppUser> users() {
        return users.findAll();
    }

    public AppUser setBanned(long telegramId, boolean banned) {
        if (!users.setBanned(telegramId, banned)) {
            throw new BookingException("Користувача не знайдено.");
        }
        return users.find(telegramId).orElseThrow();
    }
}
