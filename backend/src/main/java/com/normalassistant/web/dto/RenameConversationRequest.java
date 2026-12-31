package com.normalassistant.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 重命名会话请求。 */
public record RenameConversationRequest(@NotBlank @Size(max = 128) String title) {
}
