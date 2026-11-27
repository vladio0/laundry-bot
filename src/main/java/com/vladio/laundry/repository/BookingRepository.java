package com.vladio.laundry.repository;

import com.vladio.laundry.domain.Booking;
import com.vladio.laundry.domain.BookingStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public class BookingRepository {

    private static final RowMapper<Booking> MAPPER = (rs, i) -> new Booking(
            rs.getLong("id"),
            rs.getLong("telegram_id"),
            rs.getObject("booking_date", LocalDate.class),
            rs.getInt("start_hour"),
            BookingStatus.valueOf(rs.getString("status")),
            rs.getString("payment_code"),
            rs.getInt("price_uah"),
            toInstant(rs.getTimestamp("created_at")),
            toInstant(rs.getTimestamp("paid_at")));

    private static final String LIVE = " status IN ('PENDING_PAYMENT', 'PAID') ";

    private final JdbcClient jdbc;

    public BookingRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Throws {@link org.springframework.dao.DuplicateKeyException} if the slot is already taken. */
    public Booking insert(long telegramId, LocalDate date, int hour, String paymentCode, int priceUah) {
        return jdbc.sql("""
                        INSERT INTO bookings (telegram_id, booking_date, start_hour, status, payment_code, price_uah)
                        VALUES (:tg, :date, :hour, 'PENDING_PAYMENT', :code, :price)
                        RETURNING *""")
                .param("tg", telegramId).param("date", date).param("hour", hour)
                .param("code", paymentCode).param("price", priceUah)
                .query(MAPPER).single();
    }

    public Optional<Booking> find(long id) {
        return jdbc.sql("SELECT * FROM bookings WHERE id = :id").param("id", id).query(MAPPER).optional();
    }

    public Optional<Booking> findLiveByPaymentCode(String code) {
        return jdbc.sql("SELECT * FROM bookings WHERE upper(payment_code) = upper(:code) AND" + LIVE)
                .param("code", code).query(MAPPER).optional();
    }

    public List<Booking> findLiveBetween(LocalDate from, LocalDate toInclusive) {
        return jdbc.sql("SELECT * FROM bookings WHERE booking_date BETWEEN :from AND :to AND" + LIVE
                        + "ORDER BY booking_date, start_hour")
                .param("from", from).param("to", toInclusive).query(MAPPER).list();
    }

    public List<Booking> findLiveForUserFrom(long telegramId, LocalDate from) {
        return jdbc.sql("SELECT * FROM bookings WHERE telegram_id = :tg AND booking_date >= :from AND" + LIVE
                        + "ORDER BY booking_date, start_hour")
                .param("tg", telegramId).param("from", from).query(MAPPER).list();
    }

    public List<Booking> findPendingCreatedBefore(Instant cutoff) {
        return jdbc.sql("SELECT * FROM bookings WHERE status = 'PENDING_PAYMENT' AND created_at < :cutoff")
                .param("cutoff", Timestamp.from(cutoff)).query(MAPPER).list();
    }

    /** Atomic status transition; returns false if the booking was no longer in {@code from}. */
    public boolean transition(long id, BookingStatus from, BookingStatus to, String paymentRef) {
        String stamp = switch (to) {
            case PAID -> ", paid_at = now(), payment_ref = :ref";
            case CANCELLED, EXPIRED -> ", cancelled_at = now()";
            default -> "";
        };
        var spec = jdbc.sql("UPDATE bookings SET status = :to" + stamp + " WHERE id = :id AND status = :from")
                .param("to", to.name()).param("from", from.name()).param("id", id);
        if (to == BookingStatus.PAID) {
            spec = spec.param("ref", paymentRef);
        }
        return spec.update() > 0;
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
