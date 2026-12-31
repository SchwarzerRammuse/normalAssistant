package com.normalassistant.auth;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

/** MySQL 版用户 Repository。 */
@Repository
public class JdbcUserRepository implements UserRepository {

    private static final String SELECT_COLUMNS =
            "id, username, password_hash, role, status, created_at, updated_at";

    private final JdbcTemplate jdbcTemplate;

    public JdbcUserRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<UserRecord> findById(long id) {
        List<UserRecord> rows = jdbcTemplate.query(
                "SELECT " + SELECT_COLUMNS + " FROM app_user WHERE id = ?",
                (rs, rowNum) -> map(rs),
                id);
        return rows.stream().findFirst();
    }

    @Override
    public Optional<UserRecord> findByUsername(String username) {
        List<UserRecord> rows = jdbcTemplate.query(
                "SELECT " + SELECT_COLUMNS + " FROM app_user WHERE username = ?",
                (rs, rowNum) -> map(rs),
                username);
        return rows.stream().findFirst();
    }

    @Override
    public List<UserRecord> listAll() {
        return jdbcTemplate.query(
                "SELECT " + SELECT_COLUMNS + " FROM app_user ORDER BY id",
                (rs, rowNum) -> map(rs));
    }

    @Override
    public long create(String username, String passwordHash, String role, boolean enabled) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO app_user (username, password_hash, role, status)
                    VALUES (?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, username);
            ps.setString(2, passwordHash);
            ps.setString(3, role);
            ps.setInt(4, enabled ? 1 : 0);
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("插入 app_user 后未取得自增 id");
        }
        return key.longValue();
    }

    @Override
    public void updateRoleAndStatus(long id, String role, boolean enabled) {
        jdbcTemplate.update(
                "UPDATE app_user SET role = ?, status = ? WHERE id = ?",
                role, enabled ? 1 : 0, id);
    }

    @Override
    public void updatePassword(long id, String passwordHash) {
        jdbcTemplate.update(
                "UPDATE app_user SET password_hash = ? WHERE id = ?",
                passwordHash, id);
    }

    @Override
    public void delete(long id) {
        jdbcTemplate.update("DELETE FROM app_user WHERE id = ?", id);
    }

    @Override
    public long countAdmins() {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM app_user WHERE role = 'admin' AND status = 1",
                Long.class);
        return count == null ? 0 : count;
    }

    private static UserRecord map(ResultSet rs) throws SQLException {
        return new UserRecord(
                rs.getLong("id"),
                rs.getString("username"),
                rs.getString("password_hash"),
                rs.getString("role"),
                rs.getInt("status") == 1,
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class));
    }
}
