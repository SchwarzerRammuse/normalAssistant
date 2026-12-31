package com.normalassistant.conversation;

/** token 用量超过用户或会话配额。 */
public class TokenQuotaExceededException extends RuntimeException {

    public TokenQuotaExceededException(String message) {
        super(message);
    }
}
