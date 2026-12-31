package com.normalassistant.document;

import java.util.List;

import com.normalassistant.document.repository.DocumentChunkRecord;
import com.normalassistant.document.repository.DocumentRecord;
import com.normalassistant.document.repository.DocumentVersionRecord;

/** 文档管理接口返回视图。 */
public final class DocumentViews {

    private DocumentViews() {
    }

    public record DocumentDetail(DocumentRecord document, List<DocumentVersionRecord> versions) {
    }

    public record ChunkPage(long total, int page, int size, List<DocumentChunkRecord> items) {
    }
}
