package com.normalassistant.generation;

/** 调用大模型生成回答失败（上游错误、空回答等）。 */
public class ChatGenerationException extends RuntimeException {

    public ChatGenerationException(String message) {
        super(message);
    }

    public ChatGenerationException(String message, Throwable cause) {
        super(message, cause);
    }
}
