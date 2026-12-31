package com.normalassistant.document.repository;

import java.time.LocalDateTime;

/** document 表记录（逻辑文档，跨版本稳定）。 */
public record DocumentRecord(
        long id,
        String title,
        Long ownerUserId,
        String visibility,
        Long activeVersionId,
        String status,
        Long createdBy,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
