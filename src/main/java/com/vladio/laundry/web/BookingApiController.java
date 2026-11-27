package com.vladio.laundry.web;

import com.vladio.laundry.config.LaundryProperties;
import com.vladio.laundry.config.MonobankProperties;
import com.vladio.laundry.domain.AppUser;
import com.vladio.laundry.domain.Booking;
import com.vladio.laundry.domain.BookingStatus;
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

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Endpoints used by every Mini App user. */
@RestController
@RequestMapping("/api")
public class BookingApiController {

    public record Me(long telegramId, String firstName, boolean admin, boolean banned,
                     int priceUah, String jarUrl, int paymentTimeoutMinutes,
                     String weekdayHours, String weekendHours) {
    }

    public record BookingDto(long id, LocalDate date, int hour, String timeRange, BookingStatus status,
                             String paymentCode, int priceUah, Instant payBefore) {
    }

    public record BookRequest(@NotNull LocalDate date, @NotNull @Min(0) @Max(23) Integer hour) {
    }

    private final BookingService bookings;
    private final LaundryProperties props;
    private final MonobankProperties mono;

    public BookingApiController(BookingService bookings, LaundryProperties props, MonobankProperties mono) {
        this.bookings = bookings;
        this.props = props;
        this.mono = mono;
    }

    @GetMapping("/me")
    public Me me(AppUser user) {
        return new Me(user.telegramId(), user.firstName(), props.isAdmin(user.telegramId()), user.banned(),
                props.priceUah(), mono.jarUrl(), props.paymentTimeoutMinutes(),
                "%d:00–%d:00".formatted(props.weekdayFirstSlot(), props.weekdayLastSlot() + 1),
                "%d:00–%d:00".formatted(props.weekendFirstSlot(), props.weekendLastSlot() + 1));
    }

    @GetMapping("/week")
    public List<BookingService.DayView> week(AppUser user) {
        return bookings.week(user.telegramId());
    }

    @GetMapping("/bookings")
    public List<BookingDto> myBookings(AppUser user) {
        return bookings.upcomingFor(user.telegramId()).stream().map(this::toDto).toList();
    }

    @PostMapping("/bookings")
    public BookingDto book(AppUser user, @Valid @RequestBody BookRequest req) {
        return toDto(bookings.book(user, req.date(), req.hour()));
    }

    @DeleteMapping("/bookings/{id}")
    public void cancel(AppUser user, @PathVariable long id) {
        bookings.cancel(id, user.telegramId(), false);
    }

    BookingDto toDto(Booking b) {
        Instant payBefore = b.status() == BookingStatus.PENDING_PAYMENT && props.paymentTimeoutMinutes() > 0
                ? b.createdAt().plus(Duration.ofMinutes(props.paymentTimeoutMinutes()))
                : null;
        return new BookingDto(b.id(), b.date(), b.hour(), b.timeRange(), b.status(),
                b.paymentCode(), b.priceUah(), payBefore);
    }
}
