package com.normalassistant.auth;

import java.time.LocalDateTime;

/** 对外返回的用户信息，不包含密码哈希。 */
public record UserView(
        long id,
        String username,
        String role,
        boolean enabled,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public static UserView from(UserRecord record) {
        return new UserView(
                record.id(),
                record.username(),
                record.role(),
                record.enabled(),
                record.createdAt(),
                record.updatedAt());
    }
}
