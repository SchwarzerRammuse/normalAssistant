package com.normalassistant.indexing;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.normalassistant.document.DocumentException;
import com.normalassistant.document.DocumentProcessingService;
import com.normalassistant.document.DocumentViews.ChunkPage;
import com.normalassistant.document.repository.DocumentChunkRecord;
import com.normalassistant.document.repository.DocumentRepository;
import com.normalassistant.document.repository.DocumentVersionRecord;
import com.normalassistant.runtime.RuntimeConfigEntry;
import com.normalassistant.runtime.RuntimeConfigRepository;

/** 向量管理：切片状态查看、异步建立索引/失败重试、HNSW 参数配置。 */
@Service
public class VectorAdminService {

    private static final Logger log = LoggerFactory.getLogger(VectorAdminService.class);

    public static final String SCOPE_GLOBAL = "global";
    public static final long GLOBAL_SCOPE_ID = 0L;

    private static final String KEY_HNSW_M = "index.hnsw_m";
    private static final String KEY_HNSW_EF_CONSTRUCT = "index.hnsw_ef_construct";
    private static final String KEY_HNSW_EF_SEARCH = "index.hnsw_ef_search";
    private static final String CONFIG_TYPE_INDEX = "index";
    private static final int MAX_PAGE_SIZE = 100;
    private static final String EF_SEARCH_NOTE =
            "ef_search 已持久化到 runtime_config；当前 Spring AI QdrantVectorStore 未暴露查询级 hnsw_ef 参数，检索暂未应用该值。";

    private final DocumentRepository documentRepository;
    private final ChunkIndexRepository chunkIndexRepository;
    private final DocumentProcessingService processingService;
    private final RuntimeConfigRepository configRepository;
    private final QdrantAdminClient qdrantAdminClient;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "normal-assistant-vector-indexer");
        thread.setDaemon(true);
        return thread;
    });
    private final Map<Long, JobState> jobs = new ConcurrentHashMap<>();

    public VectorAdminService(
            DocumentRepository documentRepository,
            ChunkIndexRepository chunkIndexRepository,
            DocumentProcessingService processingService,
            RuntimeConfigRepository configRepository,
            QdrantAdminClient qdrantAdminClient) {
        this.documentRepository = documentRepository;
        this.chunkIndexRepository = chunkIndexRepository;
        this.processingService = processingService;
        this.configRepository = configRepository;
        this.qdrantAdminClient = qdrantAdminClient;
    }

    public ChunkPage listChunks(long versionId, String status, String keyword, int page, int size) {
        requireVersion(versionId);
        if (status != null && !status.isBlank()
                && !List.of("pending", "indexed", "failed", "archived").contains(status.strip())) {
            throw new DocumentException(
                    DocumentException.Kind.BAD_REQUEST, "status 只能是 pending / indexed / failed / archived");
        }
        if (page < 0) {
            throw new DocumentException(DocumentException.Kind.BAD_REQUEST, "page 不能小于 0");
        }
        if (size <= 0 || size > MAX_PAGE_SIZE) {
            throw new DocumentException(
                    DocumentException.Kind.BAD_REQUEST, "size 必须在 1-" + MAX_PAGE_SIZE + " 之间");
        }
        long total = chunkIndexRepository.countChunks(versionId, status, keyword);
        List<DocumentChunkRecord> items = chunkIndexRepository.listChunks(
                versionId, status, keyword, page * size, size);
        return new ChunkPage(total, page, size, items);
    }

    public ChunkStatusCounts chunkStats(long versionId) {
        requireVersion(versionId);
        return chunkIndexRepository.countByStatus(versionId);
    }

    /** 启动异步向量化任务，立即返回当前状态；同一版本已有运行中任务时直接返回它。 */
    public IndexJobStatus startIndexing(long versionId, boolean retryFailed) {
        DocumentVersionRecord version = requireVersion(versionId);
        ChunkStatusCounts counts = chunkIndexRepository.countByStatus(versionId);
        if (counts.total() == 0) {
            throw new DocumentException(
                    DocumentException.Kind.BAD_REQUEST, "版本没有切片，请先通过文档重试接口重新解析");
        }
        if (!List.of("ready", "failed").contains(version.status())) {
            throw new DocumentException(
                    DocumentException.Kind.BAD_REQUEST,
                    "当前版本状态不支持建立索引: " + version.status());
        }

        AtomicBoolean started = new AtomicBoolean(false);
        JobState state = jobs.compute(versionId, (id, existing) -> {
            if (existing != null && "RUNNING".equals(existing.state)) {
                return existing;
            }
            started.set(true);
            return new JobState("RUNNING", null, null, null, LocalDateTime.now(), null);
        });
        if (started.get()) {
            executor.submit(() -> runIndexing(versionId, retryFailed));
        }
        return toStatus(versionId, state);
    }

    public IndexJobStatus status(long versionId) {
        requireVersion(versionId);
        JobState state = jobs.get(versionId);
        if (state == null) {
            return new IndexJobStatus(
                    versionId, "IDLE", null, null, null, null, null,
                    chunkIndexRepository.countByStatus(versionId));
        }
        return toStatus(versionId, state);
    }

    private void runIndexing(long versionId, boolean retryFailed) {
        ChunkStatusCounts before = chunkIndexRepository.countByStatus(versionId);
        int expected = retryFailed
                ? Math.toIntExact(before.pending() + before.failed())
                : Math.toIntExact(before.pending());
        JobState started = jobs.get(versionId);
        updateState(versionId, new JobState(
                "RUNNING", 0L, expected, null, started.startedAt(), null));
        try {
            VectorIndexResult result = processingService.indexExistingVersion(versionId, retryFailed);
            updateState(versionId, new JobState(
                    "COMPLETED", (long) result.indexedCount(), expected, null,
                    started.startedAt(), LocalDateTime.now()));
            log.info("文档版本 {} 后台向量化完成：本次处理 {} 条", versionId, result.indexedCount());
        } catch (RuntimeException ex) {
            log.warn("文档版本 {} 后台向量化失败：{}", versionId, ex.getMessage());
            ChunkStatusCounts after = chunkIndexRepository.countByStatus(versionId);
            long remaining = after.pending() + after.failed();
            long processed = Math.max(0, expected - remaining);
            updateState(versionId, new JobState(
                    "FAILED", processed, expected, safeMessage(ex),
                    started.startedAt(), LocalDateTime.now()));
        }
    }

    private void updateState(long versionId, JobState state) {
        jobs.put(versionId, state);
    }

    private IndexJobStatus toStatus(long versionId, JobState state) {
        return new IndexJobStatus(
                versionId,
                state.state,
                state.processed,
                state.expected,
                state.errorMessage,
                state.startedAt,
                state.finishedAt,
                chunkIndexRepository.countByStatus(versionId));
    }

    public VectorSettings getVectorSettings() {
        int m = parseInt(KEY_HNSW_M, 16);
        int efConstruct = parseInt(KEY_HNSW_EF_CONSTRUCT, 100);
        int efSearch = parseInt(KEY_HNSW_EF_SEARCH, 128);
        LocalDateTime updatedAt = null;
        for (String key : List.of(KEY_HNSW_M, KEY_HNSW_EF_CONSTRUCT, KEY_HNSW_EF_SEARCH)) {
            LocalDateTime candidate = configRepository.findOne(SCOPE_GLOBAL, GLOBAL_SCOPE_ID, key)
                    .map(RuntimeConfigEntry::updatedAt)
                    .orElse(null);
            if (candidate != null && (updatedAt == null || candidate.isAfter(updatedAt))) {
                updatedAt = candidate;
            }
        }
        return new VectorSettings(m, efConstruct, efSearch, updatedAt, EF_SEARCH_NOTE);
    }

    /** 先调用 Qdrant 更新 m / ef_construct，成功后再写入 runtime_config（含 ef_search）。 */
    public VectorSettings updateVectorSettings(int m, int efConstruct, int efSearch) {
        if (m < 4 || m > 64) {
            throw new IllegalArgumentException("m 必须在 [4, 64] 范围内");
        }
        if (efConstruct < 4 || efConstruct > 1000) {
            throw new IllegalArgumentException("ef_construct 必须在 [4, 1000] 范围内");
        }
        if (efSearch < 4 || efSearch > 1000) {
            throw new IllegalArgumentException("ef_search 必须在 [4, 1000] 范围内");
        }
        qdrantAdminClient.updateHnsw(m, efConstruct);
        configRepository.upsert(SCOPE_GLOBAL, GLOBAL_SCOPE_ID, CONFIG_TYPE_INDEX, KEY_HNSW_M, String.valueOf(m));
        configRepository.upsert(
                SCOPE_GLOBAL, GLOBAL_SCOPE_ID, CONFIG_TYPE_INDEX, KEY_HNSW_EF_CONSTRUCT, String.valueOf(efConstruct));
        configRepository.upsert(
                SCOPE_GLOBAL, GLOBAL_SCOPE_ID, CONFIG_TYPE_INDEX, KEY_HNSW_EF_SEARCH, String.valueOf(efSearch));
        return getVectorSettings();
    }

    private DocumentVersionRecord requireVersion(long versionId) {
        return documentRepository.findVersion(versionId)
                .orElseThrow(() -> new DocumentException(
                        DocumentException.Kind.NOT_FOUND, "文档版本不存在: " + versionId));
    }

    private int parseInt(String key, int defaultValue) {
        return configRepository.findOne(SCOPE_GLOBAL, GLOBAL_SCOPE_ID, key)
                .map(RuntimeConfigEntry::configValue)
                .map(String::trim)
                .map(value -> {
                    try {
                        return Integer.parseInt(value);
                    } catch (NumberFormatException ex) {
                        return defaultValue;
                    }
                })
                .orElse(defaultValue);
    }

    private static String safeMessage(Throwable ex) {
        String message = ex.getMessage();
        return message == null || message.isBlank() ? ex.getClass().getSimpleName() : message;
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }

    private record JobState(
            String state,
            Long processed,
            Integer expected,
            String errorMessage,
            LocalDateTime startedAt,
            LocalDateTime finishedAt) {
    }
}
