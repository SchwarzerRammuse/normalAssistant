package com.normalassistant.web;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.normalassistant.auth.CurrentUser;
import com.normalassistant.document.DocumentImportService;
import com.normalassistant.document.DocumentViews.ChunkPage;
import com.normalassistant.document.DocumentViews.DocumentDetail;

/** 管理端文档与版本管理接口（仅 admin）。 */
@RestController
@RequestMapping("/api/manage/documents")
public class ManageDocumentController {

    private final DocumentImportService documentService;

    public ManageDocumentController(DocumentImportService documentService) {
        this.documentService = documentService;
    }

    @GetMapping
    public List<DocumentDetail> list() {
        return documentService.listDocuments();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public DocumentDetail uploadNew(
            @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser currentUser,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "title", required = false) String title) {
        return documentService.uploadNew(file, title, currentUser);
    }

    @GetMapping("/{documentId}")
    public DocumentDetail detail(@PathVariable long documentId) {
        return documentService.getDocument(documentId);
    }

    @PostMapping("/{documentId}/versions")
    @ResponseStatus(HttpStatus.CREATED)
    public DocumentDetail uploadNewVersion(
            @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser currentUser,
            @PathVariable long documentId,
            @RequestParam("file") MultipartFile file) {
        return documentService.uploadNewVersion(documentId, file, currentUser);
    }

    @PostMapping("/{documentId}/versions/{versionId}/activate")
    public DocumentDetail activate(
            @PathVariable long documentId,
            @PathVariable long versionId) {
        return documentService.activateVersion(documentId, versionId);
    }

    @PostMapping("/{documentId}/versions/{versionId}/retry")
    public DocumentDetail retry(
            @PathVariable long documentId,
            @PathVariable long versionId) {
        return documentService.retryVersion(documentId, versionId);
    }

    @GetMapping("/{documentId}/versions/{versionId}/chunks")
    public ChunkPage listChunks(
            @PathVariable long documentId,
            @PathVariable long versionId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword) {
        return documentService.listChunks(documentId, versionId, page, size, keyword);
    }

    @DeleteMapping("/{documentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long documentId) {
        documentService.deleteDocument(documentId);
    }
}
