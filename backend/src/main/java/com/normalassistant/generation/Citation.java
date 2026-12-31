package com.normalassistant.generation;

/**
 * 回答中 [编号] 对应的引用快照，随助手消息一起落库。
 * 保存当时的文档标题、版本号、章节与原文片段，后续文档更新或删除不影响历史会话展示。
 */
public record Citation(
        int index,
        long chunkId,
        long documentId,
        long versionId,
        String documentTitle,
        int versionNo,
        int chunkIndex,
        String headingPath,
        Integer blockStart,
        Integer blockEnd,
        String text,
        double retrievalScore,
        double rerankScore) {

    public Citation {
        if (index <= 0) {
            throw new IllegalArgumentException("citation index 必须从 1 开始");
        }
        if (documentTitle == null || documentTitle.isBlank()) {
            documentTitle = "未知文档";
        }
        headingPath = headingPath == null ? "" : headingPath;
        text = text == null ? "" : text;
    }
}
