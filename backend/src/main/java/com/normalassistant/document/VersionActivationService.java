package com.normalassistant.document;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.normalassistant.document.repository.DocumentRecord;
import com.normalassistant.document.repository.DocumentRepository;
import com.normalassistant.indexing.QdrantAdminClient;

/**
 * 文档 active 版本切换。
 *
 * <p>先把 MySQL 的 active_version_id 切到新版本并归档旧版本，再清理旧版本在 Qdrant 的点。
 * 在线检索始终带 version_id IN activeVersionIds 过滤，所以即使 Qdrant 点清理失败，
 * 旧版本也不会被召回；清理失败只记录 WARN，不回滚已经生效的版本切换。</p>
 */
@Service
public class VersionActivationService {

    private static final Logger log = LoggerFactory.getLogger(VersionActivationService.class);

    private final DocumentRepository documentRepository;
    private final QdrantAdminClient qdrantAdminClient;

    public VersionActivationService(
            DocumentRepository documentRepository,
            QdrantAdminClient qdrantAdminClient) {
        this.documentRepository = documentRepository;
        this.qdrantAdminClient = qdrantAdminClient;
    }

    public void switchActive(DocumentRecord document, long targetVersionId) {
        Long oldVersionId = document.activeVersionId();
        if (oldVersionId != null && oldVersionId != targetVersionId) {
            documentRepository.archiveVersion(oldVersionId);
        }
        documentRepository.updateActiveVersion(document.id(), targetVersionId);

        if (oldVersionId != null && oldVersionId != targetVersionId) {
            try {
                qdrantAdminClient.deleteVersionPoints(oldVersionId);
            } catch (RuntimeException ex) {
                log.warn("清理旧 active 版本 {} 的 Qdrant 向量点失败（检索已按 active version 过滤）：{}",
                        oldVersionId, ex.getMessage());
            }
        }
    }
}
