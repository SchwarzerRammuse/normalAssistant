package com.normalassistant.document.chunk;

import java.util.ArrayList;
import java.util.List;

import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.Encoding;
import com.knuddels.jtokkit.api.EncodingType;

/**
 * 基于 jtokkit CL100K_BASE 的 token 计数器。
 *
 * <p>把切片大小作为预算使用；后续可替换为与 embedding 模型一致的 tokenizer 实现。</p>
 */
public final class JtokkitTokenCounter implements TokenCounter {

    private final Encoding encoding;

    public JtokkitTokenCounter() {
        this(Encodings.newDefaultEncodingRegistry().getEncoding(EncodingType.CL100K_BASE));
    }

    public JtokkitTokenCounter(Encoding encoding) {
        if (encoding == null) {
            throw new IllegalArgumentException("encoding 不能为空");
        }
        this.encoding = encoding;
    }

    @Override
    public int count(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        return encoding.countTokensOrdinary(text);
    }

    @Override
    public String truncate(String text, int maxTokens) {
        if (text == null || text.isEmpty() || maxTokens <= 0) {
            return "";
        }
        if (count(text) <= maxTokens) {
            return text;
        }
        if (maxTokens == 1) {
            return "…";
        }
        int budget = maxTokens - 1;
        int low = 0;
        int high = text.length();
        while (low < high) {
            int mid = (low + high + 1) >>> 1;
            int safeMid = prefixBoundary(text, mid);
            if (count(text.substring(0, safeMid)) <= budget) {
                low = mid;
            } else {
                high = mid - 1;
            }
        }
        low = prefixBoundary(text, low);
        return text.substring(0, low).stripTrailing() + "…";
    }

    @Override
    public List<String> split(String text, int maxTokens, int overlapTokens) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        if (maxTokens <= 0) {
            throw new IllegalArgumentException("maxTokens 必须大于 0");
        }
        if (overlapTokens < 0 || overlapTokens >= maxTokens) {
            throw new IllegalArgumentException("overlapTokens 必须满足 0 <= overlapTokens < maxTokens");
        }
        if (count(text) <= maxTokens) {
            return List.of(text);
        }

        List<String> pieces = new ArrayList<>();
        int length = text.length();
        int start = 0;

        while (start < length) {
            int end = longestPrefixEnd(text, start, maxTokens);
            if (end <= start) {
                end = Math.min(length, text.offsetByCodePoints(start, 1));
            }
            String piece = text.substring(start, end).strip();
            if (!piece.isEmpty()) {
                pieces.add(piece);
            }
            if (end >= length) {
                break;
            }

            int nextStart;
            if (overlapTokens == 0) {
                nextStart = end;
            } else {
                nextStart = shortestSuffixStart(text, start, end, overlapTokens);
                if (nextStart <= start || nextStart >= end) {
                    nextStart = end;
                }
            }
            while (nextStart < end && Character.isWhitespace(text.charAt(nextStart))) {
                nextStart++;
            }
            start = nextStart;
        }
        return pieces;
    }

    private int longestPrefixEnd(String text, int start, int maxTokens) {
        int low = start;
        int high = text.length();
        while (low < high) {
            int mid = (low + high + 1) >>> 1;
            int safeMid = prefixBoundary(text, mid);
            if (count(text.substring(start, safeMid)) <= maxTokens) {
                low = mid;
            } else {
                high = mid - 1;
            }
        }
        int safeLow = prefixBoundary(text, low);
        return Math.max(start, safeLow);
    }

    private int shortestSuffixStart(String text, int start, int end, int maxTokens) {
        int low = start;
        int high = end;
        while (low < high) {
            int mid = (low + high) >>> 1;
            int safeMid = suffixBoundary(text, mid, end);
            if (count(text.substring(safeMid, end)) <= maxTokens) {
                high = mid;
            } else {
                low = mid + 1;
            }
        }
        int result = suffixBoundary(text, low, end);
        return Math.min(result, end);
    }

    private static int prefixBoundary(String text, int index) {
        if (index <= 0) {
            return 0;
        }
        if (index < text.length() && Character.isLowSurrogate(text.charAt(index))
                && Character.isHighSurrogate(text.charAt(index - 1))) {
            return index - 1;
        }
        return index;
    }

    private static int suffixBoundary(String text, int index, int end) {
        if (index <= 0 || index >= end) {
            return index;
        }
        if (Character.isLowSurrogate(text.charAt(index))
                && Character.isHighSurrogate(text.charAt(index - 1))) {
            return index + 1;
        }
        return index;
    }
}
