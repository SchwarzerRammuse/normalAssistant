package com.normalassistant.retrieval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class KeywordChunkRetrieverTest {

    @Test
    void shouldApplyPermissionFilterOnlyForNormalUser() {
        String normalSql = KeywordChunkRetriever.buildSql(false);
        String adminSql = KeywordChunkRetriever.buildSql(true);

        assertThat(normalSql)
                .contains("d.active_version_id = ch.version_id")
                .contains("ch.embedding_status = 'indexed'")
                .contains("d.visibility = 'PUBLIC'")
                .contains("d.owner_user_id = ?");
        assertThat(adminSql)
                .contains("d.active_version_id = ch.version_id")
                .doesNotContain("d.visibility = 'PUBLIC'")
                .doesNotContain("d.owner_user_id = ?");
    }

    @Test
    void shouldRejectInvalidArguments() {
        KeywordChunkRetriever retriever = new KeywordChunkRetriever(mock(JdbcTemplate.class));
        DocumentAccessScope scope = DocumentAccessScope.normal(10L);

        assertThatThrownBy(() -> retriever.search(" ", 10, scope))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> retriever.search("问题", 0, scope))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> retriever.search("问题", 10, null))
                .isInstanceOf(NullPointerException.class);
    }
}
