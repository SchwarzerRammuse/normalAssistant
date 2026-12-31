package com.normalassistant.generation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.normalassistant.document.chunk.TokenCounter;
import com.normalassistant.retrieval.RerankedChunk;
import com.normalassistant.retrieval.RetrievedChunk;

class PromptContextBuilderTest {

    private static final CitationMetadataResolver RESOLVER = (documentId, versionId, chunkId) -> {
        if (chunkId == 101L) {
            return new CitationMetadata("星云项目运维手册", 3, 4, 6);
        }
        if (chunkId == 103L) {
            return new CitationMetadata("发布流程规范", 2, null, null);
        }
        return CitationMetadata.unknown();
    };

    @Test
    void shouldFormatBlocksNumberCitationsAndDeduplicateChunks() {
        PromptContextBuilder builder = new PromptContextBuilder(
                new CharTokenCounter(), new ContextOptions(1000, 5), RESOLVER);
        RetrievedChunk gray = chunk(101, 2, "灰度发布第一批切流 5%，错误率超过 1% 时回滚。", "二、灰度发布流程", 0.70);
        RetrievedChunk duplicateId = chunk(101, 2, "同一 chunkId 的另一段文本", "二、灰度发布流程", 0.65);
        RetrievedChunk duplicateText = chunk(102, 3, "灰度发布第一批切流 5%，错误率超过 1% 时回滚。", "二、灰度发布流程", 0.60);
        RetrievedChunk other = chunk(103, 1, "极光发布窗口机制：每周二、周四 20:00 开启。", "", 0.40);
        RetrievedChunk blank = chunk(104, 4, "   ", "空章节", 0.30);
        List<RerankedChunk> ranked = Arrays.asList(
                new RerankedChunk(gray, 0.95, 1, 1),
                new RerankedChunk(duplicateId, 0.80, 2, 2),
                new RerankedChunk(duplicateText, 0.75, 3, 3),
                new RerankedChunk(other, 0.35, 4, 4),
                new RerankedChunk(blank, 0.10, 5, 5),
                null);

        BuiltContext context = builder.build(ranked);

        assertThat(context.citations()).hasSize(2);
        Citation first = context.citations().get(0);
        assertThat(first.index()).isEqualTo(1);
        assertThat(first.chunkId()).isEqualTo(101L);
        assertThat(first.documentId()).isEqualTo(3L);
        assertThat(first.versionId()).isEqualTo(7L);
        assertThat(first.documentTitle()).isEqualTo("星云项目运维手册");
        assertThat(first.versionNo()).isEqualTo(3);
        assertThat(first.chunkIndex()).isEqualTo(2);
        assertThat(first.headingPath()).isEqualTo("二、灰度发布流程");
        assertThat(first.blockStart()).isEqualTo(4);
        assertThat(first.blockEnd()).isEqualTo(6);
        assertThat(first.retrievalScore()).isEqualTo(0.70);
        assertThat(first.rerankScore()).isEqualTo(0.95);

        Citation second = context.citations().get(1);
        assertThat(second.index()).isEqualTo(2);
        assertThat(second.chunkId()).isEqualTo(103L);
        assertThat(second.headingPath()).isEqualTo("");

        assertThat(context.text())
                .contains("[1] 文档：《星云项目运维手册》 v3 | 章节：二、灰度发布流程 | 切片 #2 | 块 4-6")
                .contains("灰度发布第一批切流 5%")
                .contains("[2] 文档：《发布流程规范》 v2 | 章节：无章节 | 切片 #1")
                .doesNotContain("同一 chunkId")
                .doesNotContain("[3]");
        assertThat(context.tokenCount()).isEqualTo(context.text().length());
    }

    @Test
    void shouldRespectTokenBudgetAndKeepCitationNumbersContiguous() {
        PromptContextBuilder builder = new PromptContextBuilder(
                new CharTokenCounter(), new ContextOptions(90, 5), RESOLVER);
        RetrievedChunk tooLarge = chunk(201, 1, "这是一段很长的内容".repeat(10), "长章节", 0.9);
        RetrievedChunk small = chunk(202, 2, "短内容", "短章节", 0.5);
        List<RerankedChunk> ranked = List.of(
                new RerankedChunk(tooLarge, 0.9, 1, 1),
                new RerankedChunk(small, 0.5, 2, 2));

        BuiltContext context = builder.build(ranked);

        assertThat(context.citations()).hasSize(1);
        assertThat(context.citations().get(0).index()).isEqualTo(1);
        assertThat(context.citations().get(0).chunkId()).isEqualTo(202L);
        assertThat(context.citations().get(0).documentTitle()).isEqualTo("未知文档");
        assertThat(context.text()).contains("[1]").doesNotContain("[2]");
        assertThat(context.tokenCount()).isLessThanOrEqualTo(90);
    }

    @Test
    void shouldRespectMaxChunksAndHandleEmptyInput() {
        PromptContextBuilder limited = new PromptContextBuilder(
                new CharTokenCounter(), new ContextOptions(5000, 1), RESOLVER);
        List<RerankedChunk> ranked = List.of(
                new RerankedChunk(chunk(301, 1, "第一条", "甲", 0.9), 0.9, 1, 1),
                new RerankedChunk(chunk(302, 2, "第二条", "乙", 0.8), 0.8, 2, 2));
        assertThat(limited.build(ranked).citations()).hasSize(1);

        PromptContextBuilder builder = new PromptContextBuilder(
                new CharTokenCounter(), new ContextOptions(1000, 5), RESOLVER);
        assertThat(builder.build(List.of())).isEqualTo(BuiltContext.empty());
        assertThat(builder.build(null)).isEqualTo(BuiltContext.empty());

        assertThatThrownBy(() -> new ContextOptions(0, 5))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ContextOptions(100, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static RetrievedChunk chunk(
            long chunkId, int chunkIndex, String text, String headingPath, double retrievalScore) {
        return new RetrievedChunk(
                "point-" + chunkId,
                chunkId,
                3L,
                7L,
                chunkIndex,
                text,
                20,
                headingPath,
                "PUBLIC",
                0L,
                retrievalScore);
    }

    /** 测试中用字符数近似 token 数，专测上下文预算与编号逻辑，不依赖真实 tokenizer。 */
    private static class CharTokenCounter implements TokenCounter {

        @Override
        public int count(String text) {
            return text == null ? 0 : text.length();
        }

        @Override
        public String truncate(String text, int maxTokens) {
            if (text == null || maxTokens <= 0) {
                return "";
            }
            return text.length() <= maxTokens ? text : text.substring(0, maxTokens);
        }

        @Override
        public List<String> split(String text, int maxTokens, int overlapTokens) {
            if (text == null || text.isEmpty()) {
                return List.of();
            }
            return Arrays.asList(text.split("(?<=\\G.{" + maxTokens + "})"));
        }
    }
}
