package com.normalassistant.rerank;

/** rerank 返回的一条排序结果：原候选下标 + 相关性分数。 */
public record RerankItem(int index, double relevanceScore) {

    public RerankItem {
        if (index < 0) {
            throw new IllegalArgumentException("rerank index 不能小于 0");
        }
        if (!Double.isFinite(relevanceScore)) {
            throw new IllegalArgumentException("relevanceScore 必须是有限数字");
        }
    }
}
