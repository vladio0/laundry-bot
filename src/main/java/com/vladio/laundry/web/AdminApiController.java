package com.vladio.laundry.web;

import com.vladio.laundry.domain.AppUser;
import com.vladio.laundry.domain.BookingException;
import com.vladio.laundry.domain.BookingStatus;
import com.vladio.laundry.domain.SlotBlock;
import com.vladio.laundry.service.AdminService;
import com.vladio.laundry.service.BookingService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/** Owner panel. {@link com.vladio.laundry.security.AuthInterceptor} rejects non-admins. */
@RestController
@RequestMapping("/api/admin")
public class AdminApiController {

    public record AdminBookingDto(long id, LocalDate date, int hour, String timeRange, BookingStatus status,
                                  String paymentCode, long telegramId, String userName, boolean userBanned) {
    }

    public record BlockRequest(@NotNull LocalDate date, @Min(0) @Max(23) Integer hour, String reason) {
    }

    private final AdminService admin;
    private final BookingService bookings;

    public AdminApiController(AdminService admin, BookingService bookings) {
        this.admin = admin;
        this.bookings = bookings;
    }

    @GetMapping("/bookings")
    public List<AdminBookingDto> bookings() {
        return admin.upcomingWeek().stream().map(ab -> {
            var b = ab.booking();
            return new AdminBookingDto(b.id(), b.date(), b.hour(), b.timeRange(), b.status(), b.paymentCode(),
                    b.telegramId(), ab.user().displayName(), ab.user().banned());
        }).toList();
    }

    @PostMapping("/bookings/{id}/paid")
    public void markPaid(@PathVariable long id) {
        if (!bookings.markPaid(id, "manual")) {
            throw new BookingException("Запис не очікує оплати.");
        }
    }

    @DeleteMapping("/bookings/{id}")
    public void cancel(AppUser me, @PathVariable long id) {
        bookings.cancel(id, me.telegramId(), true);
    }

    @GetMapping("/blocks")
    public List<SlotBlock> blocks() {
        return admin.upcomingBlocks();
    }

    @PostMapping("/blocks")
    public SlotBlock block(@Valid @RequestBody BlockRequest req) {
        return admin.block(req.date(), req.hour(), req.reason());
    }

    @DeleteMapping("/blocks/{id}")
    public void unblock(@PathVariable long id) {
        admin.unblock(id);
    }

    @GetMapping("/users")
    public List<AppUser> users() {
        return admin.users();
    }

    @PostMapping("/users/{telegramId}/ban")
    public AppUser ban(AppUser me, @PathVariable long telegramId) {
        if (me.telegramId() == telegramId) {
            throw new BookingException("Не можна заблокувати себе.");
        }
        return admin.setBanned(telegramId, true);
    }

    @DeleteMapping("/users/{telegramId}/ban")
    public AppUser unban(@PathVariable long telegramId) {
        return admin.setBanned(telegramId, false);
    }
}
