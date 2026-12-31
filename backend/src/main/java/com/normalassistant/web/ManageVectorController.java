package com.normalassistant.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.normalassistant.document.DocumentViews.ChunkPage;
import com.normalassistant.indexing.ChunkStatusCounts;
import com.normalassistant.indexing.IndexJobStatus;
import com.normalassistant.indexing.VectorAdminService;
import com.normalassistant.indexing.VectorSettings;

/** 管理端向量管理接口（仅 admin）。 */
@RestController
@RequestMapping("/api/manage/vector")
public class ManageVectorController {

    private final VectorAdminService vectorAdminService;

    public ManageVectorController(VectorAdminService vectorAdminService) {
        this.vectorAdminService = vectorAdminService;
    }

    @GetMapping("/versions/{versionId}/chunks")
    public ChunkPage chunks(
            @PathVariable long versionId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return vectorAdminService.listChunks(versionId, status, keyword, page, size);
    }

    @GetMapping("/versions/{versionId}/chunk-stats")
    public ChunkStatusCounts chunkStats(@PathVariable long versionId) {
        return vectorAdminService.chunkStats(versionId);
    }

    @PostMapping("/versions/{versionId}/index")
    public IndexJobStatus startIndexing(
            @PathVariable long versionId,
            @RequestParam(defaultValue = "false") boolean retryFailed) {
        return vectorAdminService.startIndexing(versionId, retryFailed);
    }

    @GetMapping("/versions/{versionId}/index/status")
    public IndexJobStatus indexStatus(@PathVariable long versionId) {
        return vectorAdminService.status(versionId);
    }

    @GetMapping("/settings")
    public VectorSettings settings() {
        return vectorAdminService.getVectorSettings();
    }

    @PutMapping("/settings")
    public VectorSettings updateSettings(@RequestBody VectorSettingsRequest request) {
        if (request == null || request.m() == null || request.efConstruct() == null || request.efSearch() == null) {
            throw new IllegalArgumentException("m、efConstruct、efSearch 都不能为空");
        }
        return vectorAdminService.updateVectorSettings(request.m(), request.efConstruct(), request.efSearch());
    }

    public record VectorSettingsRequest(Integer m, Integer efConstruct, Integer efSearch) {
    }
}
