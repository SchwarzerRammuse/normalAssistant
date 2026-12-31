package com.normalassistant.document.chunk;

import java.util.List;

/** 文本 token 计数与切分抽象。 */
public interface TokenCounter {

    int count(String text);

    String truncate(String text, int maxTokens);

    List<String> split(String text, int maxTokens, int overlapTokens);
}
