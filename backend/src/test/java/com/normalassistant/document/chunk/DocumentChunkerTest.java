package com.normalassistant.document.chunk;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.normalassistant.document.parser.BlockType;
import com.normalassistant.document.parser.DocumentBlock;
import com.normalassistant.document.parser.ParsedDocument;

class DocumentChunkerTest {

    @Test
    void shouldStartNewChunkWhenHeadingChangesAndKeepHeadingInChunk() {
        ParsedDocument doc = new ParsedDocument(List.of(
                block(1, "第一章", "第一章"),
                block(2, "第一章正文", "第一章"),
                block(3, "第二章", "第二章"),
                block(4, "第二章正文", "第二章")), 20);
        DocumentChunker chunker = new DocumentChunker(new CharTokenCounter(), new ChunkingOptions(100, 200, 0));

        List<DocumentChunkDraft> chunks = chunker.chunk(doc);

        assertThat(chunks).hasSize(2);
        assertThat(chunks.get(0).chunkIndex()).isEqualTo(1);
        assertThat(chunks.get(0).headingPath()).isEqualTo("第一章");
        assertThat(chunks.get(0).text()).isEqualTo("第一章\n\n第一章正文");
        assertThat(chunks.get(0).blockStart()).isEqualTo(1);
        assertThat(chunks.get(0).blockEnd()).isEqualTo(2);
        assertThat(chunks.get(1).headingPath()).isEqualTo("第二章");
        assertThat(chunks.get(1).text()).isEqualTo("第二章\n\n第二章正文");
        assertThat(chunks.get(1).contentHash()).isNotBlank();
    }

    @Test
    void shouldFlushAtTargetAndCarryOverlapWithinSameHeading() {
        ParsedDocument doc = new ParsedDocument(List.of(
                block(1, "aaaa", "H"),
                block(2, "bbbb", "H"),
                block(3, "cccc", "H"),
                block(4, "dddd", "H")), 16);
        // 每块 4 token，分隔符按 2；target=8：第一片 aaaa+bbbb=10，加入 c 前触发换片；overlap=4 取上一块 bbbb
        DocumentChunker chunker = new DocumentChunker(new CharTokenCounter(), new ChunkingOptions(8, 30, 4));

        List<DocumentChunkDraft> chunks = chunker.chunk(doc);

        assertThat(chunks).hasSize(3);
        assertThat(chunks.get(0).text()).isEqualTo("aaaa\n\nbbbb");
        assertThat(chunks.get(1).text()).isEqualTo("bbbb\n\ncccc");
        assertThat(chunks.get(1).blockStart()).isEqualTo(2);
        assertThat(chunks.get(2).text()).isEqualTo("cccc\n\ndddd");
    }

    @Test
    void shouldSplitOversizedSingleBlockWithOverlap() {
        ParsedDocument doc = new ParsedDocument(List.of(
                block(1, "0123456789", "H")), 10);
        // 分隔符 2 token，max=6, overlap=2；按字符窗口切分
        DocumentChunker chunker = new DocumentChunker(new CharTokenCounter(), new ChunkingOptions(4, 6, 2));

        List<DocumentChunkDraft> chunks = chunker.chunk(doc);

        assertThat(chunks.size()).isGreaterThan(1);
        assertThat(chunks).allSatisfy(c -> {
            assertThat(c.tokenCount()).isLessThanOrEqualTo(6);
            assertThat(c.headingPath()).isEqualTo("H");
            assertThat(c.blockStart()).isEqualTo(1);
        });
        // 相邻切片存在重叠内容
        String first = chunks.get(0).text();
        String second = chunks.get(1).text();
        assertThat(second.startsWith(first.substring(first.length() - 2))).isTrue();
    }

    @Test
    void shouldReturnEmptyForBlankDocument() {
        DocumentChunker chunker = new DocumentChunker(new CharTokenCounter(), ChunkingOptions.defaults());
        assertThat(chunker.chunk(new ParsedDocument(List.of(), 0))).isEmpty();
    }

    private static DocumentBlock block(int index, String text, String headingPath) {
        return new DocumentBlock(index, BlockType.PARAGRAPH, text, headingPath);
    }

    /** 测试用 token 计数器：1 字符 = 1 token，按字符窗口切分。 */
    private static final class CharTokenCounter implements TokenCounter {

        @Override
        public int count(String text) {
            return text == null ? 0 : text.length();
        }

        @Override
        public String truncate(String text, int maxTokens) {
            return text == null || text.length() <= maxTokens ? text : text.substring(0, maxTokens) + "…";
        }

        @Override
        public List<String> split(String text, int maxTokens, int overlapTokens) {
            List<String> pieces = new ArrayList<>();
            int start = 0;
            while (start < text.length()) {
                int end = Math.min(text.length(), start + maxTokens);
                pieces.add(text.substring(start, end));
                if (end >= text.length()) {
                    break;
                }
                start = Math.max(end - overlapTokens, start + 1);
            }
            return pieces;
        }
    }
}
