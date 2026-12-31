package com.normalassistant.indexing;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.normalassistant.document.repository.DocumentChunkRecord;

/** MySQL 版切片向量化状态 Repository。 */
@Repository
public class JdbcChunkIndexRepository implements ChunkIndexRepository {

    private static final String PENDING_SQL = """
            SELECT ch.id, ch.document_id, ch.version_id, ch.chunk_index, ch.text, ch.token_count,
                   ch.heading_path,
                   COALESCE(JSON_UNQUOTE(JSON_EXTRACT(ch.metadata, '$.source_type')), 'text') AS source_type,
                   d.visibility, d.owner_user_id
            FROM document_chunk ch
            JOIN document d ON d.id = ch.document_id
            WHERE ch.version_id = ? AND ch.embedding_status = 'pending'
            ORDER BY ch.chunk_index
            LIMIT ?
            """;

    private static final String CHUNK_COLUMNS =
            "id, document_id, version_id, chunk_index, text, token_count, heading_path, block_start, block_end, "
            + "content_hash, qdrant_point_id, embedding_status, created_at";

    private final JdbcTemplate jdbcTemplate;

    public JdbcChunkIndexRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<ChunkIndexRecord> findPendingChunks(long versionId, int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit 必须大于 0");
        }
        return jdbcTemplate.query(
                PENDING_SQL,
                (rs, rowNum) -> mapIndexRecord(rs),
                versionId,
                limit);
    }

    @Override
    public void markIndexed(long chunkId, String qdrantPointId) {
        int updated = jdbcTemplate.update(
                "UPDATE document_chunk SET embedding_status = 'indexed', qdrant_point_id = ? WHERE id = ?",
                qdrantPointId,
                chunkId);
        if (updated != 1) {
            throw new IllegalStateException(
                    "标记切片 indexed 失败，chunkId=" + chunkId + "，updated=" + updated);
        }
    }

    @Override
    public void markFailed(long chunkId) {
        jdbcTemplate.update(
                "UPDATE document_chunk SET embedding_status = 'failed' WHERE id = ?",
                chunkId);
    }

    @Override
    public int resetFailedToPending(long versionId) {
        return jdbcTemplate.update("""
                UPDATE document_chunk
                SET embedding_status = 'pending', qdrant_point_id = NULL
                WHERE version_id = ? AND embedding_status = 'failed'
                """, versionId);
    }

    @Override
    public int resetAllToPending(long versionId) {
        return jdbcTemplate.update("""
                UPDATE document_chunk
                SET embedding_status = 'pending', qdrant_point_id = NULL
                WHERE version_id = ?
                """, versionId);
    }

    @Override
    public ChunkStatusCounts countByStatus(long versionId) {
        return jdbcTemplate.queryForObject("""
                SELECT COUNT(*) AS total,
                       COALESCE(SUM(CASE WHEN embedding_status = 'pending' THEN 1 ELSE 0 END), 0) AS pending,
                       COALESCE(SUM(CASE WHEN embedding_status = 'indexed' THEN 1 ELSE 0 END), 0) AS indexed,
                       COALESCE(SUM(CASE WHEN embedding_status = 'failed' THEN 1 ELSE 0 END), 0) AS failed,
                       COALESCE(SUM(CASE WHEN embedding_status = 'archived' THEN 1 ELSE 0 END), 0) AS archived
                FROM document_chunk
                WHERE version_id = ?
                """, (rs, rowNum) -> new ChunkStatusCounts(
                        rs.getLong("total"),
                        rs.getLong("pending"),
                        rs.getLong("indexed"),
                        rs.getLong("failed"),
                        rs.getLong("archived")),
                versionId);
    }

    @Override
    public List<DocumentChunkRecord> listChunks(
            long versionId, String status, String keyword, int offset, int limit) {
        StringBuilder sql = new StringBuilder("SELECT " + CHUNK_COLUMNS + " FROM document_chunk WHERE version_id = ?");
        List<Object> args = new ArrayList<>();
        args.add(versionId);
        appendFilters(sql, args, status, keyword);
        sql.append(" ORDER BY chunk_index LIMIT ? OFFSET ?");
        args.add(limit);
        args.add(offset);
        return jdbcTemplate.query(sql.toString(), (rs, rowNum) -> mapChunk(rs), args.toArray());
    }

    @Override
    public long countChunks(long versionId, String status, String keyword) {
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM document_chunk WHERE version_id = ?");
        List<Object> args = new ArrayList<>();
        args.add(versionId);
        appendFilters(sql, args, status, keyword);
        Long count = jdbcTemplate.queryForObject(sql.toString(), Long.class, args.toArray());
        return count == null ? 0 : count;
    }

    private static void appendFilters(StringBuilder sql, List<Object> args, String status, String keyword) {
        if (status != null && !status.isBlank()) {
            sql.append(" AND embedding_status = ?");
            args.add(status.strip());
        }
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND text LIKE ?");
            args.add("%" + keyword.strip() + "%");
        }
    }

    private static ChunkIndexRecord mapIndexRecord(ResultSet rs) throws SQLException {
        return new ChunkIndexRecord(
                rs.getLong("id"),
                rs.getLong("document_id"),
                rs.getLong("version_id"),
                rs.getInt("chunk_index"),
                rs.getString("text"),
                rs.getInt("token_count"),
                rs.getString("heading_path"),
                rs.getString("source_type"),
                rs.getString("visibility"),
                nullableLong(rs, "owner_user_id"));
    }

    private static DocumentChunkRecord mapChunk(ResultSet rs) throws SQLException {
        return new DocumentChunkRecord(
                rs.getLong("id"),
                rs.getLong("document_id"),
                rs.getLong("version_id"),
                rs.getInt("chunk_index"),
                rs.getString("text"),
                rs.getInt("token_count"),
                rs.getString("heading_path"),
                rs.getObject("block_start", Integer.class),
                rs.getObject("block_end", Integer.class),
                rs.getString("content_hash"),
                rs.getString("qdrant_point_id"),
                rs.getString("embedding_status"),
                rs.getObject("created_at", java.time.LocalDateTime.class));
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }
}
