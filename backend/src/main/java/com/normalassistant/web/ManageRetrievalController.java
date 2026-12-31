package com.normalassistant.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.normalassistant.auth.CurrentUser;
import com.normalassistant.retrieval.ChunkSearchService;
import com.normalassistant.retrieval.DocumentAccessScope;
import com.normalassistant.retrieval.SearchOutcome;

/** 管理端混合检索调试接口：用当前默认参数执行 dense + keyword + RRF + rerank 并返回完整链路（仅 admin）。 */
@RestController
@RequestMapping("/api/manage/retrieval")
public class ManageRetrievalController {

    private final ChunkSearchService chunkSearchService;

    public ManageRetrievalController(ChunkSearchService chunkSearchService) {
        this.chunkSearchService = chunkSearchService;
    }

    @GetMapping("/search")
    public SearchOutcome search(
            @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser currentUser,
            @RequestParam("query") String query) {
        return chunkSearchService.searchWithTrace(query, DocumentAccessScope.admin(currentUser.id()));
    }
}
