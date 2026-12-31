package com.normalassistant.retrieval;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 基于 MySQL InnoDB FULLTEXT（ngram 分词）的关键词召回。
 *
 * <p>只召回满足以下条件的切片，与 dense 分支保持同一候选集合：
 * - 切片已写入 Qdrant（embedding_status='indexed' 且 qdrant_point_id 非空）；
 * - 所属文档未删除，且切片版本就是文档当前 active_version_id；
 * - normal 用户仅可见 PUBLIC 或 owner_user_id 等于自己的文档。</p>
 *
 * <p>按 MATCH ... AGAINST 相关度降序取 keywordTopK 条。</p>
 */
@Service
public class KeywordChunkRetriever {

    private static final Logger log = LoggerFactory.getLogger(KeywordChunkRetriever.class);

    private static final String BASE_SQL = """
            SELECT ch.id, ch.document_id, ch.version_id, ch.chunk_index, ch.text, ch.token_count,
                   ch.heading_path, ch.qdrant_point_id, d.visibility, d.owner_user_id,
                   MATCH(ch.text) AGAINST (? IN NATURAL LANGUAGE MODE) AS kw_score
            FROM document_chunk ch
            JOIN document d ON d.id = ch.document_id
            WHERE ch.embedding_status = 'indexed'
              AND ch.qdrant_point_id IS NOT NULL
              AND d.deleted_at IS NULL
              AND d.active_version_id = ch.version_id
              AND MATCH(ch.text) AGAINST (? IN NATURAL LANGUAGE MODE)
            """;

    private static final String PERMISSION_FILTER =
            " AND (d.visibility = 'PUBLIC' OR d.owner_user_id = ?)";

    private static final String ORDER_AND_LIMIT = " ORDER BY kw_score DESC, ch.id ASC LIMIT ?";

    private final JdbcTemplate jdbcTemplate;

    public KeywordChunkRetriever(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate 不能为空");
    }

    public List<RetrievedChunk> search(String query, int topK, DocumentAccessScope scope) {
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("关键词召回 query 不能为空");
        }
        if (topK <= 0) {
            throw new IllegalArgumentException("关键词召回 topK 必须大于 0");
        }
        Objects.requireNonNull(scope, "scope 不能为空");

        String trimmedQuery = query.strip();
        List<Object> args = new ArrayList<>();
        args.add(trimmedQuery);
        args.add(trimmedQuery);
        if (!scope.admin()) {
            args.add(scope.userId());
        }
        args.add(topK);

        try {
            List<RetrievedChunk> results = jdbcTemplate.query(
                    buildSql(scope.admin()),
                    (rs, rowNum) -> mapRow(rs),
                    args.toArray());
            log.info("关键词召回完成：topK={}，命中={}，admin={}",
                    topK, results.size(), scope.admin());
            return results;
        } catch (RuntimeException ex) {
            throw new RetrievalException("关键词召回失败，topK=" + topK, ex);
        }
    }

    static String buildSql(boolean admin) {
        String sql = BASE_SQL;
        if (!admin) {
            sql += PERMISSION_FILTER;
        }
        return sql + ORDER_AND_LIMIT;
    }

    private static RetrievedChunk mapRow(ResultSet rs) throws SQLException {
        long ownerUserId = rs.getLong("owner_user_id");
        if (rs.wasNull()) {
            ownerUserId = 0L;
        }
        return new RetrievedChunk(
                rs.getString("qdrant_point_id"),
                rs.getLong("id"),
                rs.getLong("document_id"),
                rs.getLong("version_id"),
                rs.getInt("chunk_index"),
                rs.getString("text"),
                rs.getInt("token_count"),
                rs.getString("heading_path"),
                rs.getString("visibility"),
                ownerUserId,
                rs.getDouble("kw_score"));
    }
}
