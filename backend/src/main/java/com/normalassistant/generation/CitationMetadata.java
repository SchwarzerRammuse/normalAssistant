package com.normalassistant.generation;

/** 生成引用快照需要的文档/版本/切片定位元数据。 */
public record CitationMetadata(
        String documentTitle,
        int versionNo,
        Integer blockStart,
        Integer blockEnd) {

    public CitationMetadata {
        if (documentTitle == null || documentTitle.isBlank()) {
            documentTitle = "未知文档";
        }
    }

    public static CitationMetadata unknown() {
        return new CitationMetadata("未知文档", 0, null, null);
    }
}
