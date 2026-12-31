package com.normalassistant.auth;

import java.util.List;
import java.util.Optional;

/** app_user 表的持久化操作。 */
public interface UserRepository {

    Optional<UserRecord> findById(long id);

    Optional<UserRecord> findByUsername(String username);

    List<UserRecord> listAll();

    long create(String username, String passwordHash, String role, boolean enabled);

    void updateRoleAndStatus(long id, String role, boolean enabled);

    void updatePassword(long id, String passwordHash);

    void delete(long id);

    long countAdmins();
}
