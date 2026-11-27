package com.vladio.laundry.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;

@Repository
public class PaymentRepository {

    private final JdbcClient jdbc;

    public PaymentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Records a statement item; returns false if it was already processed (webhook retry). */
    public boolean recordIfNew(String statementId, String account, BigDecimal amountUah, String comment) {
        return jdbc.sql("""
                        INSERT INTO payments (statement_id, account, amount_uah, comment)
                        VALUES (:id, :acc, :amount, :comment) ON CONFLICT (statement_id) DO NOTHING""")
                .param("id", statementId).param("acc", account).param("amount", amountUah)
                .param("comment", comment).update() > 0;
    }

    public void linkBooking(String statementId, long bookingId) {
        jdbc.sql("UPDATE payments SET booking_id = :b WHERE statement_id = :id")
                .param("b", bookingId).param("id", statementId).update();
    }
}
