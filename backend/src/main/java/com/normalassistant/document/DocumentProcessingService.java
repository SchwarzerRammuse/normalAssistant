package com.normalassistant.document;

import java.io.InputStream;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import com.normalassistant.config.AsyncConfig;
import com.normalassistant.document.chunk.DocumentChunkDraft;
import com.normalassistant.document.chunk.DocumentChunker;
import com.normalassistant.document.parser.DocumentParseException;
import com.normalassistant.document.parser.DocumentParserRegistry;
import com.normalassistant.document.parser.ParsedDocument;
import com.normalassistant.document.repository.DocumentRecord;
import com.normalassistant.document.repository.DocumentRepository;
import com.normalassistant.document.repository.DocumentVersionRecord;
import com.normalassistant.document.storage.DocumentStorage;
import com.normalassistant.indexing.ChunkIndexRepository;
import com.normalassistant.indexing.ChunkStatusCounts;
import com.normalassistant.indexing.ChunkVectorIndexService;
import com.normalassistant.indexing.VectorIndexException;
import com.normalassistant.indexing.VectorIndexResult;

/**
 * 文档版本的后台处理：解析 → 切片 → 向量化入库 → ready，
 * 索引成功后按版本激活策略切换 active；失败时记录失败状态并保留已生成的切片状态。
 */
@Service
public class DocumentProcessingService {

    private static final Logger log = LoggerFactory.getLogger(DocumentProcessingService.class);
    private static final int MAX_ERROR_LENGTH = 1000;

    private final DocumentRepository documentRepository;
    private final DocumentStorage documentStorage;
    private final DocumentParserRegistry parserRegistry;
    private final DocumentChunker documentChunker;
    private final ChunkIndexRepository chunkIndexRepository;
    private final ChunkVectorIndexService chunkVectorIndexService;
    private final VersionActivationService activationService;

    public DocumentProcessingService(
            DocumentRepository documentRepository,
            DocumentStorage documentStorage,
            DocumentParserRegistry parserRegistry,
            DocumentChunker documentChunker,
            ChunkIndexRepository chunkIndexRepository,
            ChunkVectorIndexService chunkVectorIndexService,
            VersionActivationService activationService) {
        this.documentRepository = documentRepository;
        this.documentStorage = documentStorage;
        this.parserRegistry = parserRegistry;
        this.documentChunker = documentChunker;
        this.chunkIndexRepository = chunkIndexRepository;
        this.chunkVectorIndexService = chunkVectorIndexService;
        this.activationService = activationService;
    }

    @Async(AsyncConfig.DOCUMENT_TASK_EXECUTOR)
    public void processVersionAsync(long versionId) {
        processVersion(versionId);
    }

    /** 同步处理某个文档版本（完整解析 + 切片 + 向量化）；供异步任务和测试直接调用。 */
    public void processVersion(long versionId) {
        DocumentVersionRecord version = documentRepository.findVersion(versionId)
                .orElseThrow(() -> new DocumentException(
                        DocumentException.Kind.NOT_FOUND, "文档版本不存在: " + versionId));
        DocumentRecord document = documentRepository.findDocument(version.documentId())
                .orElseThrow(() -> new DocumentException(
                        DocumentException.Kind.NOT_FOUND, "文档不存在: " + version.documentId()));

        boolean chunksWritten = false;
        try {
            if (document.activeVersionId() == null) {
                documentRepository.updateDocumentStatus(document.id(), "processing");
            }
            documentRepository.updateVersionStatus(version.id(), "parsing", null);

            ParsedDocument parsed;
            try (InputStream in = documentStorage.open(version.relativePath())) {
                parsed = parserRegistry.parse(
                        version.fileType(), in, version.originalFilename());
            }
            if (parsed.blocks().isEmpty()) {
                throw new DocumentParseException("文档没有可提取的文本内容");
            }

            documentRepository.updateVersionStatus(version.id(), "chunking", null);
            List<DocumentChunkDraft> chunks = documentChunker.chunk(parsed);
            if (chunks.isEmpty()) {
                throw new DocumentParseException("切片结果为空，无法建立索引");
            }

            documentRepository.deleteChunksByVersion(version.id());
            documentRepository.insertChunks(document.id(), version.id(), chunks);
            chunksWritten = true;

            documentRepository.updateVersionStatus(version.id(), "indexing", null);
            chunkVectorIndexService.indexPending(version.id());
            int totalTokens = chunks.stream().mapToInt(DocumentChunkDraft::tokenCount).sum();

            finalizeReady(document.id(), version.id(), chunks.size(), parsed.charCount(), totalTokens);
            log.info("文档版本处理完成: documentId={}, versionId={}, chunks={}, tokens={}",
                    document.id(), version.id(), chunks.size(), totalTokens);
        } catch (Exception ex) {
            String message = errorMessage(ex);
            log.warn("文档版本处理失败: documentId={}, versionId={}, error={}",
                    document.id(), version.id(), message, ex);
            if (!chunksWritten) {
                documentRepository.deleteChunksByVersion(version.id());
            }
            documentRepository.setActivateAfterIndex(version.id(), false);
            documentRepository.updateVersionStatus(version.id(), "failed", message);
            if (document.activeVersionId() == null) {
                documentRepository.updateDocumentStatus(document.id(), "failed");
            } else {
                documentRepository.updateDocumentStatus(document.id(), "ready");
            }
        }
    }

    /**
     * 对已经切好片的版本单独建立/重试向量索引（不重新解析文档）。
     * retryFailed=true 时会把 failed 切片重置为 pending 后重试。
     */
    public VectorIndexResult indexExistingVersion(long versionId, boolean retryFailed) {
        DocumentVersionRecord version = documentRepository.findVersion(versionId)
                .orElseThrow(() -> new DocumentException(
                        DocumentException.Kind.NOT_FOUND, "文档版本不存在: " + versionId));
        DocumentRecord document = documentRepository.findDocument(version.documentId())
                .orElseThrow(() -> new DocumentException(
                        DocumentException.Kind.NOT_FOUND, "文档不存在: " + version.documentId()));
        if (version.chunkCount() <= 0) {
            throw new DocumentException(
                    DocumentException.Kind.BAD_REQUEST, "版本没有切片，请先通过文档重试接口重新解析");
        }

        try {
            documentRepository.updateVersionStatus(versionId, "indexing", null);
            if (retryFailed) {
                chunkIndexRepository.resetFailedToPending(versionId);
            }
            VectorIndexResult result = chunkVectorIndexService.indexPending(versionId);
            ChunkStatusCounts counts = chunkIndexRepository.countByStatus(versionId);
            if (counts.failed() > 0) {
                throw new VectorIndexException(
                        "仍有 " + counts.failed() + " 条 failed 切片，请使用 retryFailed=true 重试");
            }
            finalizeReady(document.id(), versionId, version.chunkCount(), version.charCount(), version.tokenCount());
            log.info("文档版本重新索引完成: documentId={}, versionId={}, indexed={}",
                    document.id(), versionId, result.indexedCount());
            return result;
        } catch (RuntimeException ex) {
            documentRepository.setActivateAfterIndex(versionId, false);
            documentRepository.updateVersionStatus(versionId, "failed", errorMessage(ex));
            if (document.activeVersionId() == null) {
                documentRepository.updateDocumentStatus(document.id(), "failed");
            } else {
                documentRepository.updateDocumentStatus(document.id(), "ready");
            }
            throw ex;
        }
    }

    private void finalizeReady(
            long documentId, long versionId, int chunkCount, int charCount, int tokenCount) {
        documentRepository.markVersionReady(versionId, chunkCount, charCount, tokenCount);
        DocumentVersionRecord refreshed = documentRepository.findVersion(versionId)
                .orElseThrow(() -> new IllegalStateException("版本不存在: " + versionId));
        DocumentRecord latestDocument = documentRepository.findDocument(documentId)
                .orElseThrow(() -> new IllegalStateException("文档不存在: " + documentId));
        if (latestDocument.activeVersionId() == null || refreshed.activateAfterIndex()) {
            activationService.switchActive(latestDocument, versionId);
            if (refreshed.activateAfterIndex()) {
                documentRepository.setActivateAfterIndex(versionId, false);
            }
        } else {
            documentRepository.updateDocumentStatus(documentId, "ready");
        }
    }

    private static String errorMessage(Exception ex) {
        String message = ex.getMessage();
        if (message == null || message.isBlank()) {
            message = ex.getClass().getSimpleName();
        }
        message = message.strip();
        if (message.length() > MAX_ERROR_LENGTH) {
            message = message.substring(0, MAX_ERROR_LENGTH);
        }
        return message;
    }
}
