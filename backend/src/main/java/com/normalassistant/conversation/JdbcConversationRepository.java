package com.normalassistant.conversation;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import com.normalassistant.debug.DebugTrace;
import com.normalassistant.generation.Citation;
import com.normalassistant.generation.TokenUsage;

import tools.jackson.databind.json.JsonMapper;

/** MySQL 版会话与聊天记录 Repository。 */
@Repository
public class JdbcConversationRepository implements ConversationRepository {

    private static final String INSERT_CONVERSATION_SQL = """
            INSERT INTO conversation (user_id, title)
            VALUES (?, ?)
            """;

    private static final String INSERT_USER_MESSAGE_SQL = """
            INSERT INTO chat_message (
                conversation_id, role, content, citations,
                prompt_tokens, completion_tokens, total_tokens, model, latency_ms
            ) VALUES (?, 'user', ?, NULL, 0, 0, 0, NULL, NULL)
            """;

    private static final String INSERT_ASSISTANT_MESSAGE_SQL = """
            INSERT INTO chat_message (
                conversation_id, role, content, citations,
                prompt_tokens, completion_tokens, total_tokens, model, latency_ms, debug_trace
            ) VALUES (?, 'assistant', ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String SELECT_CONVERSATION_SQL = """
            SELECT id, user_id, title, debug_enabled, created_at, updated_at
            FROM conversation WHERE id = ?
            """;

    private static final String SELECT_CONVERSATIONS_BY_USER_SQL = """
            SELECT id, user_id, title, debug_enabled, created_at, updated_at
            FROM conversation WHERE user_id = ?
            ORDER BY updated_at DESC, id DESC
            """;

    private static final String SELECT_ALL_CONVERSATIONS_SQL = """
            SELECT id, user_id, title, debug_enabled, created_at, updated_at
            FROM conversation ORDER BY updated_at DESC, id DESC
            """;

    private static final String SELECT_MESSAGES_SQL = """
            SELECT id, conversation_id, role, content, citations,
                   prompt_tokens, completion_tokens, total_tokens, model, latency_ms,
                   debug_trace, created_at
            FROM chat_message WHERE conversation_id = ?
            ORDER BY id
            """;

    private static final String SELECT_RECENT_MESSAGES_SQL = """
            SELECT id, conversation_id, role, content, citations,
                   prompt_tokens, completion_tokens, total_tokens, model, latency_ms,
                   debug_trace, created_at
            FROM chat_message WHERE conversation_id = ?
            ORDER BY id DESC LIMIT ?
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcConversationRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public long createConversation(long userId, String title) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    INSERT_CONVERSATION_SQL, Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, userId);
            setString(ps, 2, title);
            return ps;
        }, keyHolder);
        return requireKey(keyHolder, "conversation");
    }

    @Override
    public Optional<ConversationRecord> findConversation(long conversationId) {
        List<ConversationRecord> rows = jdbcTemplate.query(
                SELECT_CONVERSATION_SQL, (rs, rowNum) -> mapConversation(rs), conversationId);
        return rows.stream().findFirst();
    }

    @Override
    public List<ConversationRecord> listConversationsByUser(long userId) {
        return jdbcTemplate.query(
                SELECT_CONVERSATIONS_BY_USER_SQL, (rs, rowNum) -> mapConversation(rs), userId);
    }

    @Override
    public List<ConversationRecord> listAllConversations(Long userId) {
        if (userId == null) {
            return jdbcTemplate.query(
                    SELECT_ALL_CONVERSATIONS_SQL, (rs, rowNum) -> mapConversation(rs));
        }
        return listConversationsByUser(userId);
    }

    @Override
    public void touchConversation(long conversationId) {
        jdbcTemplate.update(
                "UPDATE conversation SET updated_at = CURRENT_TIMESTAMP WHERE id = ?",
                conversationId);
    }

    @Override
    public void setTitleIfBlank(long conversationId, String title) {
        jdbcTemplate.update(
                "UPDATE conversation SET title = ? WHERE id = ? AND (title IS NULL OR TRIM(title) = '')",
                title, conversationId);
    }

    @Override
    public void updateTitle(long conversationId, String title) {
        jdbcTemplate.update(
                "UPDATE conversation SET title = ? WHERE id = ?",
                title, conversationId);
    }

    @Override
    public void updateDebugEnabled(long conversationId, boolean enabled) {
        jdbcTemplate.update(
                "UPDATE conversation SET debug_enabled = ? WHERE id = ?",
                enabled ? 1 : 0, conversationId);
    }

    @Override
    public void deleteConversation(long conversationId) {
        jdbcTemplate.update("DELETE FROM conversation WHERE id = ?", conversationId);
    }

    @Override
    public long sumTokensByConversation(long conversationId) {
        Long sum = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(total_tokens), 0) FROM chat_message WHERE conversation_id = ?",
                Long.class, conversationId);
        return sum == null ? 0L : sum;
    }

    @Override
    public long sumTokensByUser(long userId) {
        Long sum = jdbcTemplate.queryForObject("""
                SELECT COALESCE(SUM(m.total_tokens), 0)
                FROM chat_message m
                JOIN conversation c ON c.id = m.conversation_id
                WHERE c.user_id = ?
                """, Long.class, userId);
        return sum == null ? 0L : sum;
    }

    @Override
    public long insertUserMessage(long conversationId, String content) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    INSERT_USER_MESSAGE_SQL, Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, conversationId);
            ps.setString(2, content);
            return ps;
        }, keyHolder);
        return requireKey(keyHolder, "chat_message(user)");
    }

    @Override
    public long insertAssistantMessage(
            long conversationId,
            String content,
            List<Citation> citations,
            TokenUsage usage,
            String model,
            long latencyMs,
            DebugTrace debugTrace) {
        String citationsJson = toJson(citations == null ? List.of() : citations, "引用 JSON");
        String debugTraceJson = debugTrace == null ? null : toJson(debugTrace, "调试链路 JSON");
        TokenUsage actualUsage = usage == null ? TokenUsage.ZERO : usage;
        int latency = (int) Math.min(Math.max(latencyMs, 0), Integer.MAX_VALUE);

        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    INSERT_ASSISTANT_MESSAGE_SQL, Statement.RETURN_GENERATED_KEYS);
            int i = 1;
            ps.setLong(i++, conversationId);
            ps.setString(i++, content);
            ps.setString(i++, citationsJson);
            ps.setInt(i++, actualUsage.promptTokens());
            ps.setInt(i++, actualUsage.completionTokens());
            ps.setInt(i++, actualUsage.totalTokens());
            setString(ps, i++, model);
            ps.setInt(i++, latency);
            setString(ps, i, debugTraceJson);
            return ps;
        }, keyHolder);
        return requireKey(keyHolder, "chat_message(assistant)");
    }

    @Override
    public List<ChatMessageRecord> listMessages(long conversationId) {
        return jdbcTemplate.query(
                SELECT_MESSAGES_SQL,
                (rs, rowNum) -> mapMessage(rs),
                conversationId);
    }

    @Override
    public List<ChatMessageRecord> listRecentMessages(long conversationId, int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit 必须大于 0");
        }
        List<ChatMessageRecord> rows = new ArrayList<>(jdbcTemplate.query(
                SELECT_RECENT_MESSAGES_SQL,
                (rs, rowNum) -> mapMessage(rs),
                conversationId,
                limit));
        Collections.reverse(rows);
        return List.copyOf(rows);
    }

    private static ConversationRecord mapConversation(ResultSet rs) throws SQLException {
        return new ConversationRecord(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("title"),
                rs.getBoolean("debug_enabled"),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class));
    }

    private static ChatMessageRecord mapMessage(ResultSet rs) throws SQLException {
        String citationsJson = rs.getString("citations");
        String debugTraceJson = rs.getString("debug_trace");
        Integer latency = rs.getObject("latency_ms") == null ? null : rs.getInt("latency_ms");
        return new ChatMessageRecord(
                rs.getLong("id"),
                rs.getLong("conversation_id"),
                rs.getString("role"),
                rs.getString("content"),
                fromCitationsJson(citationsJson),
                new TokenUsage(
                        rs.getInt("prompt_tokens"),
                        rs.getInt("completion_tokens"),
                        rs.getInt("total_tokens")),
                rs.getString("model"),
                latency,
                rs.getObject("created_at", LocalDateTime.class),
                fromDebugTraceJson(debugTraceJson));
    }

    private static long requireKey(KeyHolder keyHolder, String table) {
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("插入 " + table + " 后未取得自增 id");
        }
        return key.longValue();
    }

    private static void setString(PreparedStatement ps, int index, String value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.VARCHAR);
        } else {
            ps.setString(index, value);
        }
    }

    private static String toJson(Object value, String description) {
        try {
            return JsonMapper.shared().writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalStateException("序列化" + description + "失败", ex);
        }
    }

    private static List<Citation> fromCitationsJson(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            Citation[] values = JsonMapper.shared().readValue(json, Citation[].class);
            return values == null ? List.of() : List.of(values);
        } catch (Exception ex) {
            throw new IllegalStateException("解析 chat_message.citations JSON 失败", ex);
        }
    }

    private static DebugTrace fromDebugTraceJson(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return JsonMapper.shared().readValue(json, DebugTrace.class);
        } catch (Exception ex) {
            throw new IllegalStateException("解析 chat_message.debug_trace JSON 失败", ex);
        }
    }
}
