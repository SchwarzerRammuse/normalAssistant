package com.normalassistant.web.dto;

/** 新建会话请求，title 可选（首轮提问后会自动用问题截断生成标题）。 */
public record CreateConversationRequest(String title) {
}
