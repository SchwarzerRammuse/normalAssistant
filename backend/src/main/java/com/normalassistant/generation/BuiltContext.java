package com.normalassistant.generation;

import java.util.List;

/** 拼好的上下文文本 + 对应的引用列表。 */
public record BuiltContext(String text, List<Citation> citations, int tokenCount) {

    public BuiltContext {
        text = text == null ? "" : text;
        citations = citations == null ? List.of() : List.copyOf(citations);
        if (tokenCount < 0) {
            throw new IllegalArgumentException("tokenCount 不能小于 0");
        }
    }

    public static BuiltContext empty() {
        return new BuiltContext("", List.of(), 0);
    }
}
