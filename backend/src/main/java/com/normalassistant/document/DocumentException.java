package com.normalassistant.document;

/** 文档管理相关业务异常。 */
public class DocumentException extends RuntimeException {

    public enum Kind {
        BAD_REQUEST(400, "BAD_REQUEST"),
        NOT_FOUND(404, "DOCUMENT_NOT_FOUND"),
        CONFLICT(409, "CONFLICT"),
        IMPORT_ERROR(400, "DOCUMENT_IMPORT_ERROR");

        private final int httpStatus;
        private final String code;

        Kind(int httpStatus, String code) {
            this.httpStatus = httpStatus;
            this.code = code;
        }

        public int httpStatus() {
            return httpStatus;
        }

        public String code() {
            return code;
        }
    }

    private final Kind kind;

    public DocumentException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
