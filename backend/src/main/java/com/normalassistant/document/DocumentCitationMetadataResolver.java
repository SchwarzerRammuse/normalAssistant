package com.normalassistant.document;

import org.springframework.stereotype.Component;

import com.normalassistant.document.repository.DocumentChunkRecord;
import com.normalassistant.document.repository.DocumentRecord;
import com.normalassistant.document.repository.DocumentRepository;
import com.normalassistant.document.repository.DocumentVersionRecord;
import com.normalassistant.generation.CitationMetadata;
import com.normalassistant.generation.CitationMetadataResolver;

/** 从 MySQL 读取文档标题、版本号与切片块范围，用于生成引用快照。 */
@Component
public class DocumentCitationMetadataResolver implements CitationMetadataResolver {

    private final DocumentRepository documentRepository;

    public DocumentCitationMetadataResolver(DocumentRepository documentRepository) {
        this.documentRepository = documentRepository;
    }

    @Override
    public CitationMetadata resolve(long documentId, long versionId, long chunkId) {
        String title = documentRepository.findDocument(documentId)
                .map(DocumentRecord::title)
                .orElse("未知文档");
        int versionNo = documentRepository.findVersion(versionId)
                .map(DocumentVersionRecord::versionNo)
                .orElse(0);
        DocumentChunkRecord chunk = documentRepository.findChunk(chunkId).orElse(null);
        Integer blockStart = chunk == null ? null : chunk.blockStart();
        Integer blockEnd = chunk == null ? null : chunk.blockEnd();
        return new CitationMetadata(title, versionNo, blockStart, blockEnd);
    }
}
