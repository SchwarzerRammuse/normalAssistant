package com.normalassistant.auth;

/** 登录/注册成功响应。 */
public record AuthSession(String token, long expiresInSeconds, UserView user) {
}
