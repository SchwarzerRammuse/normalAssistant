package com.normalassistant.auth;

/** 认证与授权相关业务异常。 */
public class AuthException extends RuntimeException {

    public enum Kind {
        UNAUTHORIZED(401, "UNAUTHORIZED"),
        FORBIDDEN(403, "FORBIDDEN"),
        CONFLICT(409, "CONFLICT"),
        BAD_REQUEST(400, "BAD_REQUEST");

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

    public AuthException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
