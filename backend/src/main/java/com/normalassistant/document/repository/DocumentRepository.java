package com.normalassistant.document.repository;

import java.util.List;
import java.util.Optional;

import com.normalassistant.document.chunk.DocumentChunkDraft;

/** document / document_version / document_chunk 持久化操作。 */
public interface DocumentRepository {

    long createDocument(String title, String visibility, Long ownerUserId, Long createdBy);

    Optional<DocumentRecord> findDocument(long documentId);

    List<DocumentRecord> listDocuments();

    /** 所有未删除文档当前 active 版本 id；检索时用于限定只召回生效版本。 */
    List<Long> findActiveVersionIds();

    void updateDocumentStatus(long documentId, String status);

    void updateActiveVersion(long documentId, long versionId);

    int maxVersionNo(long documentId);

    boolean existsVersionHash(long documentId, String fileHash);

    long createVersion(
            long documentId,
            int versionNo,
            String originalFilename,
            String fileType,
            String relativePath,
            String fileHash,
            long fileSize,
            Long createdBy);

    Optional<DocumentVersionRecord> findVersion(long versionId);

    List<DocumentVersionRecord> listVersions(long documentId);

    void updateVersionStatus(long versionId, String status, String errorMessage);

    void setActivateAfterIndex(long versionId, boolean value);

    void markVersionReady(long versionId, int chunkCount, int charCount, int tokenCount);

    void archiveVersion(long versionId);

    void deleteChunksByVersion(long versionId);

    void insertChunks(long documentId, long versionId, List<DocumentChunkDraft> chunks);

    Optional<DocumentChunkRecord> findChunk(long chunkId);

    List<DocumentChunkRecord> listChunks(long versionId, String keyword, int offset, int limit);

    long countChunks(long versionId, String keyword);

    void deleteDocument(long documentId);
}
