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

/** 文档版本的后台处理：解析 → 切片 → 入库，失败时记录失败状态。 */
@Service
public class DocumentProcessingService {

    private static final Logger log = LoggerFactory.getLogger(DocumentProcessingService.class);
    private static final int MAX_ERROR_LENGTH = 1000;

    private final DocumentRepository documentRepository;
    private final DocumentStorage documentStorage;
    private final DocumentParserRegistry parserRegistry;
    private final DocumentChunker documentChunker;

    public DocumentProcessingService(
            DocumentRepository documentRepository,
            DocumentStorage documentStorage,
            DocumentParserRegistry parserRegistry,
            DocumentChunker documentChunker) {
        this.documentRepository = documentRepository;
        this.documentStorage = documentStorage;
        this.parserRegistry = parserRegistry;
        this.documentChunker = documentChunker;
    }

    @Async(AsyncConfig.DOCUMENT_TASK_EXECUTOR)
    public void processVersionAsync(long versionId) {
        processVersion(versionId);
    }

    /** 同步处理某个文档版本；供异步任务和测试直接调用。 */
    public void processVersion(long versionId) {
        DocumentVersionRecord version = documentRepository.findVersion(versionId)
                .orElseThrow(() -> new DocumentException(
                        DocumentException.Kind.NOT_FOUND, "文档版本不存在: " + versionId));
        DocumentRecord document = documentRepository.findDocument(version.documentId())
                .orElseThrow(() -> new DocumentException(
                        DocumentException.Kind.NOT_FOUND, "文档不存在: " + version.documentId()));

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
            int totalTokens = chunks.stream().mapToInt(DocumentChunkDraft::tokenCount).sum();
            documentRepository.markVersionReady(
                    version.id(), chunks.size(), parsed.charCount(), totalTokens);

            // 首个可用版本自动成为 active；后续版本等待向量化完成后由激活接口切换。
            if (document.activeVersionId() == null) {
                documentRepository.updateActiveVersion(document.id(), version.id());
            } else {
                documentRepository.updateDocumentStatus(document.id(), "ready");
            }
            log.info("文档版本处理完成: documentId={}, versionId={}, chunks={}, tokens={}",
                    document.id(), version.id(), chunks.size(), totalTokens);
        } catch (Exception ex) {
            String message = errorMessage(ex);
            log.warn("文档版本处理失败: documentId={}, versionId={}, error={}",
                    document.id(), version.id(), message, ex);
            documentRepository.deleteChunksByVersion(version.id());
            documentRepository.updateVersionStatus(version.id(), "failed", message);
            if (document.activeVersionId() == null) {
                documentRepository.updateDocumentStatus(document.id(), "failed");
            } else {
                documentRepository.updateDocumentStatus(document.id(), "ready");
            }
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
