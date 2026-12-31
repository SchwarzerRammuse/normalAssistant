package com.normalassistant.document.repository;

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

import com.normalassistant.document.chunk.DocumentChunkDraft;

/** MySQL 版文档 Repository。 */
@Repository
public class JdbcDocumentRepository implements DocumentRepository {

    private static final String DOC_COLUMNS =
            "id, title, owner_user_id, visibility, active_version_id, status, created_by, created_at, updated_at";
    private static final String VERSION_COLUMNS =
            "id, document_id, version_no, original_filename, file_type, relative_path, file_hash, file_size, "
            + "status, activate_after_index, chunk_count, char_count, token_count, error_message, created_by, created_at, updated_at, indexed_at";
    private static final String CHUNK_COLUMNS =
            "id, document_id, version_id, chunk_index, text, token_count, heading_path, block_start, block_end, "
            + "content_hash, qdrant_point_id, embedding_status, created_at";

    private final JdbcTemplate jdbcTemplate;

    public JdbcDocumentRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public long createDocument(String title, String visibility, Long ownerUserId, Long createdBy) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO document (title, owner_user_id, visibility, status, created_by)
                    VALUES (?, ?, ?, 'pending', ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, title);
            if (ownerUserId == null) {
                ps.setNull(2, java.sql.Types.BIGINT);
            } else {
                ps.setLong(2, ownerUserId);
            }
            ps.setString(3, visibility);
            if (createdBy == null) {
                ps.setNull(4, java.sql.Types.BIGINT);
            } else {
                ps.setLong(4, createdBy);
            }
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("插入 document 后未取得自增 id");
        }
        return key.longValue();
    }

    @Override
    public Optional<DocumentRecord> findDocument(long documentId) {
        List<DocumentRecord> rows = jdbcTemplate.query(
                "SELECT " + DOC_COLUMNS + " FROM document WHERE id = ?",
                (rs, rowNum) -> mapDocument(rs),
                documentId);
        return rows.stream().findFirst();
    }

    @Override
    public List<DocumentRecord> listDocuments() {
        return jdbcTemplate.query(
                "SELECT " + DOC_COLUMNS + " FROM document WHERE deleted_at IS NULL ORDER BY updated_at DESC, id DESC",
                (rs, rowNum) -> mapDocument(rs));
    }

    @Override
    public List<Long> findActiveVersionIds() {
        return jdbcTemplate.query(
                "SELECT active_version_id FROM document WHERE deleted_at IS NULL AND active_version_id IS NOT NULL ORDER BY id",
                (rs, rowNum) -> rs.getLong(1));
    }

    @Override
    public void updateDocumentStatus(long documentId, String status) {
        jdbcTemplate.update("UPDATE document SET status = ? WHERE id = ?", status, documentId);
    }

    @Override
    public void updateActiveVersion(long documentId, long versionId) {
        jdbcTemplate.update(
                "UPDATE document SET active_version_id = ?, status = 'ready' WHERE id = ?",
                versionId, documentId);
    }

    @Override
    public int maxVersionNo(long documentId) {
        Integer max = jdbcTemplate.queryForObject(
                "SELECT COALESCE(MAX(version_no), 0) FROM document_version WHERE document_id = ?",
                Integer.class,
                documentId);
        return max == null ? 0 : max;
    }

    @Override
    public boolean existsVersionHash(long documentId, String fileHash) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM document_version WHERE document_id = ? AND file_hash = ?",
                Long.class,
                documentId, fileHash);
        return count != null && count > 0;
    }

    @Override
    public long createVersion(
            long documentId,
            int versionNo,
            String originalFilename,
            String fileType,
            String relativePath,
            String fileHash,
            long fileSize,
            Long createdBy) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO document_version
                        (document_id, version_no, original_filename, file_type, relative_path, file_hash,
                         file_size, status, created_by)
                    VALUES (?, ?, ?, ?, ?, ?, ?, 'pending', ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, documentId);
            ps.setInt(2, versionNo);
            ps.setString(3, originalFilename);
            ps.setString(4, fileType);
            ps.setString(5, relativePath);
            ps.setString(6, fileHash);
            ps.setLong(7, fileSize);
            if (createdBy == null) {
                ps.setNull(8, java.sql.Types.BIGINT);
            } else {
                ps.setLong(8, createdBy);
            }
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("插入 document_version 后未取得自增 id");
        }
        return key.longValue();
    }

    @Override
    public Optional<DocumentVersionRecord> findVersion(long versionId) {
        List<DocumentVersionRecord> rows = jdbcTemplate.query(
                "SELECT " + VERSION_COLUMNS + " FROM document_version WHERE id = ?",
                (rs, rowNum) -> mapVersion(rs),
                versionId);
        return rows.stream().findFirst();
    }

    @Override
    public List<DocumentVersionRecord> listVersions(long documentId) {
        return jdbcTemplate.query(
                "SELECT " + VERSION_COLUMNS + " FROM document_version WHERE document_id = ? ORDER BY version_no DESC",
                (rs, rowNum) -> mapVersion(rs),
                documentId);
    }

    @Override
    public void updateVersionStatus(long versionId, String status, String errorMessage) {
        jdbcTemplate.update(
                "UPDATE document_version SET status = ?, error_message = ? WHERE id = ?",
                status, errorMessage, versionId);
    }

    @Override
    public void setActivateAfterIndex(long versionId, boolean value) {
        jdbcTemplate.update(
                "UPDATE document_version SET activate_after_index = ? WHERE id = ?",
                value, versionId);
    }

    @Override
    public void markVersionReady(long versionId, int chunkCount, int charCount, int tokenCount) {
        jdbcTemplate.update("""
                UPDATE document_version
                SET status = 'ready', chunk_count = ?, char_count = ?, token_count = ?,
                    error_message = NULL, indexed_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """, chunkCount, charCount, tokenCount, versionId);
    }

    @Override
    public void archiveVersion(long versionId) {
        jdbcTemplate.update("UPDATE document_version SET status = 'archived' WHERE id = ?", versionId);
        jdbcTemplate.update(
                "UPDATE document_chunk SET embedding_status = 'archived' WHERE version_id = ?",
                versionId);
    }

    @Override
    public void deleteChunksByVersion(long versionId) {
        jdbcTemplate.update("DELETE FROM document_chunk WHERE version_id = ?", versionId);
    }

    @Override
    public void insertChunks(long documentId, long versionId, List<DocumentChunkDraft> chunks) {
        if (chunks == null || chunks.isEmpty()) {
            return;
        }
        String sql = """
                INSERT INTO document_chunk
                    (document_id, version_id, chunk_index, text, token_count, heading_path,
                     block_start, block_end, metadata, content_hash, embedding_status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'pending')
                """;
        jdbcTemplate.batchUpdate(sql, chunks, chunks.size(), (ps, chunk) -> {
            ps.setLong(1, documentId);
            ps.setLong(2, versionId);
            ps.setInt(3, chunk.chunkIndex());
            ps.setString(4, chunk.text());
            ps.setInt(5, chunk.tokenCount());
            ps.setString(6, chunk.headingPath());
            if (chunk.blockStart() == null) {
                ps.setNull(7, java.sql.Types.INTEGER);
            } else {
                ps.setInt(7, chunk.blockStart());
            }
            if (chunk.blockEnd() == null) {
                ps.setNull(8, java.sql.Types.INTEGER);
            } else {
                ps.setInt(8, chunk.blockEnd());
            }
            ps.setString(9, "{\"source_type\":\"text\"}");
            ps.setString(10, chunk.contentHash());
        });
    }

    @Override
    public Optional<DocumentChunkRecord> findChunk(long chunkId) {
        List<DocumentChunkRecord> rows = jdbcTemplate.query(
                "SELECT " + CHUNK_COLUMNS + " FROM document_chunk WHERE id = ?",
                (rs, rowNum) -> mapChunk(rs),
                chunkId);
        return rows.stream().findFirst();
    }

    @Override
    public List<DocumentChunkRecord> listChunks(long versionId, String keyword, int offset, int limit) {
        if (keyword == null || keyword.isBlank()) {
            return jdbcTemplate.query(
                    "SELECT " + CHUNK_COLUMNS + " FROM document_chunk WHERE version_id = ? "
                            + "ORDER BY chunk_index LIMIT ? OFFSET ?",
                    (rs, rowNum) -> mapChunk(rs),
                    versionId, limit, offset);
        }
        String pattern = "%" + keyword.strip() + "%";
        return jdbcTemplate.query(
                "SELECT " + CHUNK_COLUMNS + " FROM document_chunk WHERE version_id = ? AND text LIKE ? "
                        + "ORDER BY chunk_index LIMIT ? OFFSET ?",
                (rs, rowNum) -> mapChunk(rs),
                versionId, pattern, limit, offset);
    }

    @Override
    public long countChunks(long versionId, String keyword) {
        Long count;
        if (keyword == null || keyword.isBlank()) {
            count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM document_chunk WHERE version_id = ?",
                    Long.class,
                    versionId);
        } else {
            count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM document_chunk WHERE version_id = ? AND text LIKE ?",
                    Long.class,
                    versionId, "%" + keyword.strip() + "%");
        }
        return count == null ? 0 : count;
    }

    @Override
    public void deleteDocument(long documentId) {
        jdbcTemplate.update("DELETE FROM document WHERE id = ?", documentId);
    }

    private static DocumentRecord mapDocument(ResultSet rs) throws SQLException {
        return new DocumentRecord(
                rs.getLong("id"),
                rs.getString("title"),
                nullableLong(rs, "owner_user_id"),
                rs.getString("visibility"),
                nullableLong(rs, "active_version_id"),
                rs.getString("status"),
                nullableLong(rs, "created_by"),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class));
    }

    private static DocumentVersionRecord mapVersion(ResultSet rs) throws SQLException {
        return new DocumentVersionRecord(
                rs.getLong("id"),
                rs.getLong("document_id"),
                rs.getInt("version_no"),
                rs.getString("original_filename"),
                rs.getString("file_type"),
                rs.getString("relative_path"),
                rs.getString("file_hash"),
                rs.getLong("file_size"),
                rs.getString("status"),
                rs.getBoolean("activate_after_index"),
                rs.getInt("chunk_count"),
                rs.getInt("char_count"),
                rs.getInt("token_count"),
                rs.getString("error_message"),
                nullableLong(rs, "created_by"),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class),
                rs.getObject("indexed_at", LocalDateTime.class));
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
                rs.getObject("created_at", LocalDateTime.class));
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }
}
