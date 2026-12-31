package com.normalassistant.rerank;

import java.util.List;

/** 把问题和候选文档交给 cross-encoder rerank 模型，返回按相关性降序的下标列表。 */
public interface RerankClient {

    /**
     * @param query     用户问题
     * @param documents 向量/关键词混合召回得到的候选切片正文
     * @param topN      最多返回多少条
     * @return 按 relevanceScore 降序的结果；index 指向传入 documents 的下标
     */
    List<RerankItem> rerank(String query, List<String> documents, int topN);
}
