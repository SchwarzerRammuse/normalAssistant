package com.normalassistant.indexing;

/** Qdrant 管理操作失败。 */
public class QdrantAdminException extends RuntimeException {

    public QdrantAdminException(String message) {
        super(message);
    }

    public QdrantAdminException(String message, Throwable cause) {
        super(message, cause);
    }
}
