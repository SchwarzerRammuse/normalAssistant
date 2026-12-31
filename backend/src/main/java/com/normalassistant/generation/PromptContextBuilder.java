package com.normalassistant.generation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.normalassistant.document.chunk.TokenCounter;
import com.normalassistant.retrieval.RerankedChunk;
import com.normalassistant.retrieval.RetrievedChunk;

/**
 * 把 rerank 后的切片组装成带编号的上下文与引用快照。
 *
 * <p>规则：
 * - 按 rerank 排名顺序处理，同一 chunkId 或相同正文只保留一次；
 * - 跳过空白正文，最多取 maxChunks 片；
 * - 按 TokenCounter 控制上下文总 token 预算，放不下的切片跳过；
 * - 只有最终进入上下文的切片才获得引用编号，编号从 [1] 连续递增。</p>
 */
@Component
public class PromptContextBuilder {

    private final TokenCounter tokenCounter;
    private final ContextOptions options;
    private final CitationMetadataResolver metadataResolver;

    public PromptContextBuilder(
            TokenCounter tokenCounter,
            ContextOptions options,
            CitationMetadataResolver metadataResolver) {
        this.tokenCounter = Objects.requireNonNull(tokenCounter, "tokenCounter 不能为空");
        this.options = Objects.requireNonNull(options, "options 不能为空");
        this.metadataResolver = Objects.requireNonNull(metadataResolver, "metadataResolver 不能为空");
    }

    public BuiltContext build(List<RerankedChunk> rankedChunks) {
        return build(rankedChunks, options);
    }

    /** 使用调用方传入的预算参数，便于会话级覆盖 context 配置。 */
    public BuiltContext build(List<RerankedChunk> rankedChunks, ContextOptions overrideOptions) {
        Objects.requireNonNull(overrideOptions, "overrideOptions 不能为空");
        if (rankedChunks == null || rankedChunks.isEmpty()) {
            return BuiltContext.empty();
        }

        List<String> blocks = new ArrayList<>();
        List<Citation> citations = new ArrayList<>();
        Set<Long> seenChunkIds = new HashSet<>();
        Set<String> seenTexts = new HashSet<>();

        for (RerankedChunk ranked : rankedChunks) {
            if (ranked == null || ranked.chunk() == null) {
                continue;
            }
            RetrievedChunk chunk = ranked.chunk();
            if (chunk.text() == null || chunk.text().isBlank()) {
                continue;
            }
            String normalizedText = chunk.text().strip();
            if (!seenChunkIds.add(chunk.chunkId()) || !seenTexts.add(normalizedText)) {
                continue;
            }
            if (citations.size() >= overrideOptions.maxChunks()) {
                break;
            }

            CitationMetadata metadata = resolveMetadata(chunk);
            int citationIndex = citations.size() + 1;
            String block = formatBlock(citationIndex, chunk, metadata, normalizedText);
            String candidateText = blocks.isEmpty()
                    ? block
                    : String.join("\n\n", blocks) + "\n\n" + block;
            if (tokenCounter.count(candidateText) > overrideOptions.maxTokens()) {
                continue;
            }

            blocks.add(block);
            citations.add(new Citation(
                    citationIndex,
                    chunk.chunkId(),
                    chunk.documentId(),
                    chunk.versionId(),
                    metadata.documentTitle(),
                    metadata.versionNo(),
                    chunk.chunkIndex(),
                    chunk.headingPath(),
                    metadata.blockStart(),
                    metadata.blockEnd(),
                    normalizedText,
                    chunk.score(),
                    ranked.rerankScore()));
        }

        String contextText = String.join("\n\n", blocks);
        return new BuiltContext(contextText, citations, tokenCounter.count(contextText));
    }

    private CitationMetadata resolveMetadata(RetrievedChunk chunk) {
        CitationMetadata metadata = metadataResolver.resolve(
                chunk.documentId(), chunk.versionId(), chunk.chunkId());
        return metadata == null ? CitationMetadata.unknown() : metadata;
    }

    private static String formatBlock(
            int index, RetrievedChunk chunk, CitationMetadata metadata, String text) {
        String heading = chunk.headingPath() == null || chunk.headingPath().isBlank()
                ? "无章节"
                : chunk.headingPath();
        StringBuilder header = new StringBuilder();
        header.append('[').append(index).append(']')
                .append(" 文档：《").append(metadata.documentTitle()).append('》')
                .append(" v").append(metadata.versionNo())
                .append(" | 章节：").append(heading)
                .append(" | 切片 #").append(chunk.chunkIndex());
        if (metadata.blockStart() != null || metadata.blockEnd() != null) {
            header.append(" | 块 ")
                    .append(metadata.blockStart() == null ? "?" : metadata.blockStart())
                    .append('-')
                    .append(metadata.blockEnd() == null ? "?" : metadata.blockEnd());
        }
        return header + "\n" + text;
    }
}
