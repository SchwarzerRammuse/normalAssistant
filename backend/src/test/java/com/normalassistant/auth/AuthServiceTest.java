package com.normalassistant.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AuthServiceTest {

    private InMemoryUserRepository repository;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        repository = new InMemoryUserRepository();
        authService = new AuthService(
                repository,
                new PasswordHasher(),
                new AuthTokenService("test-secret-0123456789", 1));
    }

    @Test
    void shouldRegisterLoginAndChangePassword() {
        AuthSession session = authService.register("alice", "secret123");
        assertThat(session.token()).isNotBlank();
        assertThat(session.user().username()).isEqualTo("alice");
        assertThat(session.user().role()).isEqualTo("normal");

        assertThatThrownBy(() -> authService.register("alice", "another123"))
                .isInstanceOf(AuthException.class)
                .extracting(ex -> ((AuthException) ex).kind())
                .isEqualTo(AuthException.Kind.CONFLICT);

        AuthSession login = authService.login("alice", "secret123");
        assertThat(login.user().id()).isEqualTo(session.user().id());
        assertThatThrownBy(() -> authService.login("alice", "wrong-pass"))
                .isInstanceOf(AuthException.class)
                .extracting(ex -> ((AuthException) ex).kind())
                .isEqualTo(AuthException.Kind.UNAUTHORIZED);

        authService.changePassword(login.user().id(), "secret123", "newSecret456");
        assertThat(authService.login("alice", "newSecret456").user().username()).isEqualTo("alice");
        assertThatThrownBy(() -> authService.login("alice", "secret123"))
                .isInstanceOf(AuthException.class);

        assertThatThrownBy(() -> authService.register("ab", "secret123"))
                .isInstanceOf(AuthException.class);
        assertThatThrownBy(() -> authService.register("bob", "123"))
                .isInstanceOf(AuthException.class);
    }

    @Test
    void shouldRejectDisabledUserLoginAndSupportAdminUserManagement() {
        UserView admin = authService.createUser("admin", "admin123", "admin");
        UserView bob = authService.createUser("bob", "bob12345", "normal");

        assertThat(authService.listUsers()).hasSize(2);
        assertThatThrownBy(() -> authService.createUser("bob", "bob12345", "normal"))
                .isInstanceOf(AuthException.class);

        UserView updated = authService.updateUser(admin.id(), bob.id(), "admin", true, "reset12345");
        assertThat(updated.role()).isEqualTo("admin");
        assertThat(authService.login("bob", "reset12345").user().role()).isEqualTo("admin");

        UserView disabled = authService.updateUser(admin.id(), bob.id(), null, false, null);
        assertThat(disabled.enabled()).isFalse();
        assertThatThrownBy(() -> authService.login("bob", "reset12345"))
                .isInstanceOf(AuthException.class)
                .extracting(ex -> ((AuthException) ex).kind())
                .isEqualTo(AuthException.Kind.FORBIDDEN);

        // 不能降级/禁用自己，也不能删除自己
        assertThatThrownBy(() -> authService.updateUser(admin.id(), admin.id(), "normal", true, null))
                .isInstanceOf(AuthException.class);
        assertThatThrownBy(() -> authService.deleteUser(admin.id(), admin.id()))
                .isInstanceOf(AuthException.class);

        authService.updateUser(admin.id(), bob.id(), "admin", true, null);
        authService.deleteUser(admin.id(), bob.id());
        assertThat(authService.listUsers()).hasSize(1);
    }

    @Test
    void shouldKeepAtLeastOneEnabledAdmin() {
        UserView admin = authService.createUser("admin", "admin123", "admin");
        assertThat(admin.role()).isEqualTo("admin");
        UserView second = authService.createUser("admin2", "admin123", "admin");
        authService.updateUser(admin.id(), second.id(), "normal", true, null);
        assertThat(authService.getUserView(second.id()).role()).isEqualTo("normal");

        UserView disabledAdmin = authService.updateUser(admin.id(), second.id(), "admin", true, null);
        assertThat(disabledAdmin.role()).isEqualTo("admin");
        authService.updateUser(admin.id(), second.id(), "normal", true, null);
        // admin 仍有启用管理员，不触发保护
        assertThat(authService.getUserView(admin.id()).role()).isEqualTo("admin");
    }

    private static class InMemoryUserRepository implements UserRepository {

        private final Map<Long, UserRecord> users = new LinkedHashMap<>();
        private long seq;

        @Override
        public Optional<UserRecord> findById(long id) {
            return Optional.ofNullable(users.get(id));
        }

        @Override
        public Optional<UserRecord> findByUsername(String username) {
            return users.values().stream()
                    .filter(u -> u.username().equals(username))
                    .findFirst();
        }

        @Override
        public List<UserRecord> listAll() {
            return new ArrayList<>(users.values());
        }

        @Override
        public long create(String username, String passwordHash, String role, boolean enabled) {
            long id = ++seq;
            LocalDateTime now = LocalDateTime.now();
            users.put(id, new UserRecord(id, username, passwordHash, role, enabled, now, now));
            return id;
        }

        @Override
        public void updateRoleAndStatus(long id, String role, boolean enabled) {
            UserRecord current = users.get(id);
            users.put(id, new UserRecord(
                    current.id(), current.username(), current.passwordHash(), role, enabled,
                    current.createdAt(), LocalDateTime.now()));
        }

        @Override
        public void updatePassword(long id, String passwordHash) {
            UserRecord current = users.get(id);
            users.put(id, new UserRecord(
                    current.id(), current.username(), passwordHash, current.role(), current.enabled(),
                    current.createdAt(), LocalDateTime.now()));
        }

        @Override
        public void delete(long id) {
            users.remove(id);
        }

        @Override
        public long countAdmins() {
            return users.values().stream()
                    .filter(u -> UserRole.ADMIN.equals(u.role()) && u.enabled())
                    .count();
        }
    }

    private static final class UserRole {
        static final String ADMIN = "admin";
    }
}
