package com.normalassistant.auth;

/** MySQL app_user 表记录。 */
public record UserRecord(
        long id,
        String username,
        String passwordHash,
        String role,
        boolean enabled,
        java.time.LocalDateTime createdAt,
        java.time.LocalDateTime updatedAt) {

    public static final String ROLE_ADMIN = "admin";
    public static final String ROLE_NORMAL = "normal";

    public boolean isAdmin() {
        return ROLE_ADMIN.equals(role);
    }
}
