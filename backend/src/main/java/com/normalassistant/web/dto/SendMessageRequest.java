package com.normalassistant.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 发送聊天消息请求。 */
public record SendMessageRequest(@NotBlank @Size(max = 4000) String question) {
}
