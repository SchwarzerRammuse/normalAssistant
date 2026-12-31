package com.normalassistant.document;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.normalassistant.auth.CurrentUser;
import com.normalassistant.document.DocumentViews.ChunkPage;
import com.normalassistant.document.DocumentViews.DocumentDetail;
import com.normalassistant.document.parser.DocumentParserRegistry;
import com.normalassistant.document.repository.DocumentChunkRecord;
import com.normalassistant.document.repository.DocumentRecord;
import com.normalassistant.document.repository.DocumentRepository;
import com.normalassistant.document.repository.DocumentVersionRecord;
import com.normalassistant.document.storage.DocumentStorage;
import com.normalassistant.indexing.ChunkIndexRepository;
import com.normalassistant.indexing.QdrantAdminClient;

/** 文档管理服务：上传、版本管理、切片查询、激活与删除。 */
@Service
public class DocumentImportService {

    private static final Logger log = LoggerFactory.getLogger(DocumentImportService.class);
    private static final long MAX_FILE_SIZE = 50L * 1024 * 1024;
    private static final int MAX_PAGE_SIZE = 100;

    private final DocumentRepository documentRepository;
    private final DocumentStorage documentStorage;
    private final DocumentParserRegistry parserRegistry;
    private final DocumentProcessingService processingService;
    private final VersionActivationService activationService;
    private final ChunkIndexRepository chunkIndexRepository;
    private final QdrantAdminClient qdrantAdminClient;

    public DocumentImportService(
            DocumentRepository documentRepository,
            DocumentStorage documentStorage,
            DocumentParserRegistry parserRegistry,
            DocumentProcessingService processingService,
            VersionActivationService activationService,
            ChunkIndexRepository chunkIndexRepository,
            QdrantAdminClient qdrantAdminClient) {
        this.documentRepository = documentRepository;
        this.documentStorage = documentStorage;
        this.parserRegistry = parserRegistry;
        this.processingService = processingService;
        this.activationService = activationService;
        this.chunkIndexRepository = chunkIndexRepository;
        this.qdrantAdminClient = qdrantAdminClient;
    }

    public List<DocumentDetail> listDocuments() {
        return documentRepository.listDocuments().stream()
                .map(doc -> new DocumentDetail(doc, documentRepository.listVersions(doc.id())))
                .toList();
    }

    public DocumentDetail getDocument(long documentId) {
        DocumentRecord document = requireDocument(documentId);
        return new DocumentDetail(document, documentRepository.listVersions(documentId));
    }

    public DocumentDetail uploadNew(MultipartFile file, String title, CurrentUser currentUser) {
        UploadedFile uploaded = validateAndRead(file);
        String docTitle = normalizeTitle(title, uploaded.safeOriginalFilename());
        long documentId = documentRepository.createDocument(
                docTitle, "PUBLIC", null, currentUser.id());
        try {
            String relativePath = documentStorage.save(
                    documentId, 1, uploaded.safeOriginalFilename(), uploaded.bytes());
            long versionId = documentRepository.createVersion(
                    documentId,
                    1,
                    uploaded.safeOriginalFilename(),
                    uploaded.fileType(),
                    relativePath,
                    uploaded.sha256(),
                    uploaded.bytes().length,
                    currentUser.id());
            processingService.processVersionAsync(versionId);
            return getDocument(documentId);
        } catch (IOException ex) {
            documentRepository.deleteDocument(documentId);
            throw new DocumentException(
                    DocumentException.Kind.IMPORT_ERROR, "保存文档文件失败: " + ex.getMessage());
        } catch (RuntimeException ex) {
            documentRepository.deleteDocument(documentId);
            documentStorage.deleteDocumentDirectory(documentId);
            throw ex;
        }
    }

    public DocumentDetail uploadNewVersion(long documentId, MultipartFile file, CurrentUser currentUser) {
        DocumentRecord document = requireDocument(documentId);
        UploadedFile uploaded = validateAndRead(file);
        if (documentRepository.existsVersionHash(documentId, uploaded.sha256())) {
            throw new DocumentException(
                    DocumentException.Kind.CONFLICT, "该文档已存在相同内容的版本");
        }
        int versionNo = documentRepository.maxVersionNo(documentId) + 1;
        try {
            String relativePath = documentStorage.save(
                    documentId, versionNo, uploaded.safeOriginalFilename(), uploaded.bytes());
            try {
                long versionId = documentRepository.createVersion(
                        documentId,
                        versionNo,
                        uploaded.safeOriginalFilename(),
                        uploaded.fileType(),
                        relativePath,
                        uploaded.sha256(),
                        uploaded.bytes().length,
                        currentUser.id());
                processingService.processVersionAsync(versionId);
            } catch (RuntimeException ex) {
                documentStorage.delete(relativePath);
                throw ex;
            }
            return getDocument(document.id());
        } catch (IOException ex) {
            throw new DocumentException(
                    DocumentException.Kind.IMPORT_ERROR, "保存文档文件失败: " + ex.getMessage());
        }
    }

    public DocumentDetail retryVersion(long documentId, long versionId) {
        DocumentRecord document = requireDocument(documentId);
        DocumentVersionRecord version = requireVersion(documentId, versionId);
        if (!"failed".equals(version.status())) {
            throw new DocumentException(
                    DocumentException.Kind.BAD_REQUEST, "只有 failed 状态的版本可以重试");
        }
        documentRepository.updateVersionStatus(versionId, "pending", null);
        if (document.activeVersionId() == null) {
            documentRepository.updateDocumentStatus(documentId, "processing");
        }
        processingService.processVersionAsync(versionId);
        return getDocument(documentId);
    }

    public DocumentDetail activateVersion(long documentId, long versionId) {
        DocumentRecord document = requireDocument(documentId);
        DocumentVersionRecord version = requireVersion(documentId, versionId);
        if ("ready".equals(version.status())) {
            if (document.activeVersionId() != null && document.activeVersionId() == versionId) {
                return getDocument(documentId);
            }
            activationService.switchActive(document, versionId);
            return getDocument(documentId);
        }
        if ("archived".equals(version.status())) {
            // 回滚：旧 active 继续服务，后台重新解析、切片、向量化，完成后自动切换 active
            documentRepository.setActivateAfterIndex(versionId, true);
            chunkIndexRepository.resetAllToPending(versionId);
            documentRepository.updateVersionStatus(versionId, "pending", null);
            processingService.processVersionAsync(versionId);
            return getDocument(documentId);
        }
        throw new DocumentException(
                DocumentException.Kind.BAD_REQUEST, "只有 ready 或 archived 状态的版本可以激活");
    }

    public ChunkPage listChunks(long documentId, long versionId, int page, int size, String keyword) {
        requireDocument(documentId);
        requireVersion(documentId, versionId);
        if (page < 0) {
            throw new DocumentException(DocumentException.Kind.BAD_REQUEST, "page 不能小于 0");
        }
        if (size <= 0 || size > MAX_PAGE_SIZE) {
            throw new DocumentException(
                    DocumentException.Kind.BAD_REQUEST, "size 必须在 1-" + MAX_PAGE_SIZE + " 之间");
        }
        long total = documentRepository.countChunks(versionId, keyword);
        List<DocumentChunkRecord> items = documentRepository.listChunks(
                versionId, keyword, page * size, size);
        return new ChunkPage(total, page, size, items);
    }

    public void deleteDocument(long documentId) {
        requireDocument(documentId);
        // 先删 Qdrant 向量点，再删源文件与 MySQL 数据；Qdrant 删除失败时保留文档，避免留下孤儿向量
        qdrantAdminClient.deleteDocumentPoints(documentId);
        documentStorage.deleteDocumentDirectory(documentId);
        documentRepository.deleteDocument(documentId);
    }

    private DocumentRecord requireDocument(long documentId) {
        return documentRepository.findDocument(documentId)
                .orElseThrow(() -> new DocumentException(
                        DocumentException.Kind.NOT_FOUND, "文档不存在: " + documentId));
    }

    private DocumentVersionRecord requireVersion(long documentId, long versionId) {
        DocumentVersionRecord version = documentRepository.findVersion(versionId)
                .orElseThrow(() -> new DocumentException(
                        DocumentException.Kind.NOT_FOUND, "文档版本不存在: " + versionId));
        if (version.documentId() != documentId) {
            throw new DocumentException(
                    DocumentException.Kind.NOT_FOUND, "文档版本不属于该文档: " + versionId);
        }
        return version;
    }

    private UploadedFile validateAndRead(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new DocumentException(DocumentException.Kind.BAD_REQUEST, "上传文件不能为空");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new DocumentException(DocumentException.Kind.BAD_REQUEST, "上传文件不能超过 50MB");
        }
        String safeOriginal = DocumentStorage.sanitizeFilename(file.getOriginalFilename());
        String fileType = extensionOf(safeOriginal);
        if (!parserRegistry.supports(fileType)) {
            throw new DocumentException(
                    DocumentException.Kind.BAD_REQUEST,
                    "仅支持 " + String.join("/", parserRegistry.supportedTypes().stream().sorted().toList()) + " 文档");
        }
        try {
            byte[] bytes = file.getBytes();
            if (bytes.length == 0) {
                throw new DocumentException(DocumentException.Kind.BAD_REQUEST, "上传文件不能为空");
            }
            if (bytes.length > MAX_FILE_SIZE) {
                throw new DocumentException(DocumentException.Kind.BAD_REQUEST, "上传文件不能超过 50MB");
            }
            return new UploadedFile(safeOriginal, fileType, bytes, sha256(bytes));
        } catch (IOException ex) {
            throw new DocumentException(
                    DocumentException.Kind.IMPORT_ERROR, "读取上传文件失败: " + ex.getMessage());
        }
    }

    private static String normalizeTitle(String title, String safeFilename) {
        String candidate = title == null ? "" : title.strip();
        if (candidate.isEmpty()) {
            candidate = stripExtension(safeFilename);
        }
        if (candidate.isEmpty()) {
            candidate = "未命名文档";
        }
        return candidate.length() > 255 ? candidate.substring(0, 255) : candidate;
    }

    private static String extensionOf(String filename) {
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) {
            return "";
        }
        return filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static String stripExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot > 0 ? filename.substring(0, dot) : filename;
    }

    private static String sha256(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 不可用", ex);
        }
    }

    private record UploadedFile(String safeOriginalFilename, String fileType, byte[] bytes, String sha256) {
    }
}
