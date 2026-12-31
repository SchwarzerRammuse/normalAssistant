package com.normalassistant.document.chunk;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

import com.normalassistant.document.parser.DocumentBlock;
import com.normalassistant.document.parser.ParsedDocument;

/**
 * 结构感知的文档切片器。
 *
 * <p>规则：</p>
 * <ul>
 *   <li>章节（headingPath）变化时强制换片，不跨章节重叠；</li>
 *   <li>同一章节内按块累积，达到 targetTokens 后下一块触发换片，单片默认不超过 maxTokens；</li>
 *   <li>换片时从前一片尾部选取不超过 overlapTokens 的完整块做重叠；</li>
 *   <li>单个块超过 maxTokens 时按 token 窗口切分并保留重叠。</li>
 * </ul>
 */
public class DocumentChunker {

    private static final String SEPARATOR = "\n\n";

    private final TokenCounter tokenCounter;
    private final ChunkingOptions options;
    private final int separatorTokens;

    public DocumentChunker() {
        this(new JtokkitTokenCounter(), ChunkingOptions.defaults());
    }

    public DocumentChunker(TokenCounter tokenCounter, ChunkingOptions options) {
        if (tokenCounter == null) {
            throw new IllegalArgumentException("tokenCounter 不能为空");
        }
        if (options == null) {
            throw new IllegalArgumentException("options 不能为空");
        }
        this.tokenCounter = tokenCounter;
        this.options = options;
        this.separatorTokens = tokenCounter.count(SEPARATOR);
    }

    public List<DocumentChunkDraft> chunk(ParsedDocument document) {
        if (document == null || document.blocks().isEmpty()) {
            return List.of();
        }

        List<DocumentChunkDraft> chunks = new ArrayList<>();
        List<ChunkEntry> current = new ArrayList<>();
        int currentTokens = 0;
        String currentHeading = null;
        int nextIndex = 1;

        for (DocumentBlock block : document.blocks()) {
            String text = block.text() == null ? "" : block.text().strip();
            if (text.isEmpty()) {
                continue;
            }
            int blockTokens = tokenCounter.count(text);

            if (!current.isEmpty() && !Objects.equals(currentHeading, block.headingPath())) {
                chunks.add(buildChunk(nextIndex++, current, currentHeading));
                current = new ArrayList<>();
                currentTokens = 0;
            }

            if (blockTokens > options.maxTokens()) {
                if (!current.isEmpty()) {
                    chunks.add(buildChunk(nextIndex++, current, currentHeading));
                    current = new ArrayList<>();
                    currentTokens = 0;
                }
                for (String piece : tokenCounter.split(text, options.maxTokens(), options.overlapTokens())) {
                    chunks.add(buildChunk(nextIndex++, List.of(
                            new ChunkEntry(block.index(), piece, tokenCounter.count(piece))), block.headingPath()));
                }
                currentHeading = block.headingPath();
                continue;
            }

            boolean exceedsMax = !current.isEmpty()
                    && currentTokens + separatorTokens + blockTokens > options.maxTokens();
            boolean reachedTarget = !current.isEmpty() && currentTokens >= options.targetTokens();

            if (exceedsMax || reachedTarget) {
                List<ChunkEntry> previous = current;
                chunks.add(buildChunk(nextIndex++, previous, currentHeading));
                current = new ArrayList<>();
                currentTokens = 0;

                List<ChunkEntry> overlap = selectOverlap(previous);
                while (!overlap.isEmpty()) {
                    int overlapTokens = joinedTokens(overlap);
                    if (overlapTokens + separatorTokens + blockTokens <= options.maxTokens()) {
                        current.addAll(overlap);
                        currentTokens = overlapTokens;
                        break;
                    }
                    overlap.remove(0);
                }
                currentHeading = block.headingPath();
            }

            if (current.isEmpty()) {
                currentHeading = block.headingPath();
            }
            current.add(new ChunkEntry(block.index(), text, blockTokens));
            currentTokens = current.size() == 1
                    ? blockTokens
                    : currentTokens + separatorTokens + blockTokens;
        }

        if (!current.isEmpty()) {
            chunks.add(buildChunk(nextIndex, current, currentHeading));
        }
        return chunks;
    }

    public ChunkingOptions options() {
        return options;
    }

    private List<ChunkEntry> selectOverlap(List<ChunkEntry> previous) {
        if (options.overlapTokens() == 0 || previous.isEmpty()) {
            return new ArrayList<>();
        }
        List<ChunkEntry> overlap = new ArrayList<>();
        int tokens = 0;
        for (int i = previous.size() - 1; i >= 0; i--) {
            ChunkEntry entry = previous.get(i);
            int candidate = overlap.isEmpty()
                    ? entry.tokens()
                    : entry.tokens() + separatorTokens + tokens;
            if (candidate > options.overlapTokens()) {
                break;
            }
            overlap.add(0, entry);
            tokens = candidate;
        }
        return overlap;
    }

    private int joinedTokens(List<ChunkEntry> entries) {
        if (entries.isEmpty()) {
            return 0;
        }
        int tokens = 0;
        for (ChunkEntry entry : entries) {
            tokens += entry.tokens();
        }
        return tokens + (entries.size() - 1) * separatorTokens;
    }

    private DocumentChunkDraft buildChunk(int index, List<ChunkEntry> entries, String headingPath) {
        String text = entries.stream()
                .map(ChunkEntry::text)
                .reduce((a, b) -> a + SEPARATOR + b)
                .orElse("");
        int tokenCount = tokenCounter.count(text);
        int blockStart = entries.get(0).blockIndex();
        int blockEnd = entries.get(entries.size() - 1).blockIndex();
        return new DocumentChunkDraft(
                index,
                text,
                tokenCount,
                headingPath,
                blockStart,
                blockEnd,
                sha256(text));
    }

    private static String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 不可用", ex);
        }
    }

    private record ChunkEntry(int blockIndex, String text, int tokens) {
    }
}
