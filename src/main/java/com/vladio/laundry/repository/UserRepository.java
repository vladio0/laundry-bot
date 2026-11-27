package com.vladio.laundry.repository;

import com.vladio.laundry.domain.AppUser;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class UserRepository {

    private static final RowMapper<AppUser> MAPPER = (rs, i) -> new AppUser(
            rs.getLong("telegram_id"), rs.getString("username"),
            rs.getString("first_name"), rs.getBoolean("banned"));

    private final JdbcClient jdbc;

    public UserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Inserts the user or refreshes their name/username; never touches the ban flag. */
    public AppUser upsert(long telegramId, String username, String firstName) {
        return jdbc.sql("""
                        INSERT INTO users (telegram_id, username, first_name) VALUES (:id, :username, :firstName)
                        ON CONFLICT (telegram_id) DO UPDATE
                            SET username = EXCLUDED.username, first_name = EXCLUDED.first_name
                        RETURNING telegram_id, username, first_name, banned""")
                .param("id", telegramId).param("username", username).param("firstName", firstName)
                .query(MAPPER).single();
    }

    public Optional<AppUser> find(long telegramId) {
        return jdbc.sql("SELECT * FROM users WHERE telegram_id = :id")
                .param("id", telegramId).query(MAPPER).optional();
    }

    public List<AppUser> findAll() {
        return jdbc.sql("SELECT * FROM users ORDER BY banned DESC, first_name").query(MAPPER).list();
    }

    public boolean setBanned(long telegramId, boolean banned) {
        return jdbc.sql("UPDATE users SET banned = :banned WHERE telegram_id = :id")
                .param("banned", banned).param("id", telegramId).update() > 0;
    }
}
