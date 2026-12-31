package com.normalassistant.retrieval;

/**
 * 检索时的文档可见范围：
 * - admin 可见全部文档（第一版全部 PUBLIC，私有文档放开后仍然适用）；
 * - normal 仅可见 PUBLIC 文档或 owner_user_id 等于自己的 PRIVATE 文档。
 */
public record DocumentAccessScope(long userId, boolean admin) {

    public DocumentAccessScope {
        if (userId <= 0) {
            throw new IllegalArgumentException("userId 必须大于 0");
        }
    }

    public static DocumentAccessScope admin(long userId) {
        return new DocumentAccessScope(userId, true);
    }

    public static DocumentAccessScope normal(long userId) {
        return new DocumentAccessScope(userId, false);
    }
}
