package com.normalassistant.web.dto;

import jakarta.validation.constraints.NotNull;

/** 会话级 debug 开关请求。 */
public record DebugModeRequest(@NotNull Boolean enabled) {
}
