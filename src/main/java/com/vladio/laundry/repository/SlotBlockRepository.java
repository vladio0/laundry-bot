package com.vladio.laundry.repository;

import com.vladio.laundry.domain.SlotBlock;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

@Repository
public class SlotBlockRepository {

    private static final RowMapper<SlotBlock> MAPPER = (rs, i) -> new SlotBlock(
            rs.getLong("id"),
            rs.getObject("block_date", LocalDate.class),
            rs.getObject("start_hour") == null ? null : rs.getInt("start_hour"),
            rs.getString("reason"));

    private final JdbcClient jdbc;

    public SlotBlockRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public SlotBlock insert(LocalDate date, Integer hour, String reason) {
        return jdbc.sql("INSERT INTO slot_blocks (block_date, start_hour, reason) VALUES (:d, :h, :r) RETURNING *")
                .param("d", date).param("h", hour).param("r", reason).query(MAPPER).single();
    }

    public List<SlotBlock> findBetween(LocalDate from, LocalDate toInclusive) {
        return jdbc.sql("SELECT * FROM slot_blocks WHERE block_date BETWEEN :from AND :to"
                        + " ORDER BY block_date, start_hour NULLS FIRST")
                .param("from", from).param("to", toInclusive).query(MAPPER).list();
    }

    public boolean delete(long id) {
        return jdbc.sql("DELETE FROM slot_blocks WHERE id = :id").param("id", id).update() > 0;
    }
}
