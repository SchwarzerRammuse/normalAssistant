package com.normalassistant.runtime;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** MySQL 版 runtime_config Repository。 */
@Repository
public class JdbcRuntimeConfigRepository implements RuntimeConfigRepository {

    private static final String COLUMNS =
            "id, scope, scope_id, config_type, config_key, config_value, updated_at";

    private final JdbcTemplate jdbcTemplate;

    public JdbcRuntimeConfigRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<RuntimeConfigEntry> findAll() {
        return jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM runtime_config ORDER BY scope, scope_id, config_key",
                (rs, rowNum) -> mapRow(rs));
    }

    @Override
    public List<RuntimeConfigEntry> findByScope(String scope, long scopeId) {
        return jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM runtime_config WHERE scope = ? AND scope_id = ? ORDER BY config_key",
                (rs, rowNum) -> mapRow(rs),
                scope,
                scopeId);
    }

    @Override
    public Optional<RuntimeConfigEntry> findOne(String scope, long scopeId, String configKey) {
        List<RuntimeConfigEntry> rows = jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM runtime_config WHERE scope = ? AND scope_id = ? AND config_key = ?",
                (rs, rowNum) -> mapRow(rs),
                scope,
                scopeId,
                configKey);
        return rows.stream().findFirst();
    }

    @Override
    public void upsert(String scope, long scopeId, String configType, String configKey, String configValue) {
        jdbcTemplate.update("""
                INSERT INTO runtime_config (scope, scope_id, config_type, config_key, config_value)
                VALUES (?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE config_type = VALUES(config_type), config_value = VALUES(config_value)
                """, scope, scopeId, configType, configKey, configValue);
    }

    @Override
    public void delete(String scope, long scopeId, String configKey) {
        jdbcTemplate.update(
                "DELETE FROM runtime_config WHERE scope = ? AND scope_id = ? AND config_key = ?",
                scope, scopeId, configKey);
    }

    private static RuntimeConfigEntry mapRow(ResultSet rs) throws SQLException {
        return new RuntimeConfigEntry(
                rs.getLong("id"),
                rs.getString("scope"),
                rs.getLong("scope_id"),
                rs.getString("config_type"),
                rs.getString("config_key"),
                rs.getString("config_value"),
                rs.getObject("updated_at", LocalDateTime.class));
    }
}
