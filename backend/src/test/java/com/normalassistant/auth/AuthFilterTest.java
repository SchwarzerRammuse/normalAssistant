package com.normalassistant.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import tools.jackson.databind.json.JsonMapper;

class AuthFilterTest {

    private AuthTokenService tokenService;
    private AuthService authService;
    private AuthFilter filter;
    private long normalUserId;
    private long adminUserId;

    @BeforeEach
    void setUp() {
        InMemoryUserRepository repo = new InMemoryUserRepository();
        PasswordHasher hasher = new PasswordHasher();
        tokenService = new AuthTokenService("filter-test-secret-12345", 1);
        authService = new AuthService(repo, hasher, tokenService);
        normalUserId = authService.register("alice", "secret123").user().id();
        adminUserId = authService.createUser("root", "root12345", "admin").id();
        filter = new AuthFilter(tokenService, authService, JsonMapper.shared());
    }

    @Test
    void shouldAllowWhitelistAndValidToken() throws Exception {
        MockFilterChain healthChain = new MockFilterChain();
        filter.doFilter(request("GET", "/api/health", null), new MockHttpServletResponse(), healthChain);
        assertThat(healthChain.getRequest()).isNotNull();

        MockHttpServletRequest request = request("GET", "/api/conversations", tokenService.issue(normalUserId));
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean invoked = new AtomicBoolean(false);
        filter.doFilter(request, response, (req, res) -> invoked.set(true));
        assertThat(invoked).isTrue();
        CurrentUser current = (CurrentUser) request.getAttribute(CurrentUser.REQUEST_ATTRIBUTE);
        assertThat(current.username()).isEqualTo("alice");
        assertThat(current.isAdmin()).isFalse();
    }

    @Test
    void shouldRejectMissingOrBadToken() throws Exception {
        MockHttpServletResponse missing = new MockHttpServletResponse();
        AtomicBoolean missingInvoked = new AtomicBoolean(false);
        filter.doFilter(request("GET", "/api/conversations", null), missing,
                (req, res) -> missingInvoked.set(true));
        assertThat(missingInvoked).isFalse();
        assertThat(missing.getStatus()).isEqualTo(401);
        assertThat(missing.getContentAsString()).contains("UNAUTHORIZED");

        MockHttpServletResponse bad = new MockHttpServletResponse();
        filter.doFilter(request("GET", "/api/conversations", "bad-token"), bad, new MockFilterChain());
        assertThat(bad.getStatus()).isEqualTo(401);
    }

    @Test
    void shouldProtectManageEndpointsWithAdminRole() throws Exception {
        MockHttpServletResponse forbidden = new MockHttpServletResponse();
        AtomicBoolean invoked = new AtomicBoolean(false);
        filter.doFilter(request("GET", "/api/manage/users", tokenService.issue(normalUserId)),
                forbidden, (req, res) -> invoked.set(true));
        assertThat(invoked).isFalse();
        assertThat(forbidden.getStatus()).isEqualTo(403);
        assertThat(forbidden.getContentAsString()).contains("FORBIDDEN");

        MockHttpServletResponse allowed = new MockHttpServletResponse();
        AtomicBoolean adminInvoked = new AtomicBoolean(false);
        MockHttpServletRequest adminRequest = request(
                "GET", "/api/manage/users", tokenService.issue(adminUserId));
        filter.doFilter(adminRequest, allowed, (req, res) -> adminInvoked.set(true));
        assertThat(adminInvoked).isTrue();
        CurrentUser current = (CurrentUser) adminRequest.getAttribute(CurrentUser.REQUEST_ATTRIBUTE);
        assertThat(current.isAdmin()).isTrue();
    }

    @Test
    void shouldRejectDisabledUserToken() throws Exception {
        authService.updateUser(adminUserId, normalUserId, "normal", false, null);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request("GET", "/api/conversations", tokenService.issue(normalUserId)),
                response, new MockFilterChain());
        assertThat(response.getStatus()).isEqualTo(403);
    }

    private static MockHttpServletRequest request(String method, String path, String token) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        if (token != null) {
            request.addHeader("Authorization", "Bearer " + token);
        }
        return request;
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
            return users.values().stream().filter(u -> u.username().equals(username)).findFirst();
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
            users.put(id, new UserRecord(current.id(), current.username(), current.passwordHash(),
                    role, enabled, current.createdAt(), LocalDateTime.now()));
        }

        @Override
        public void updatePassword(long id, String passwordHash) {
            UserRecord current = users.get(id);
            users.put(id, new UserRecord(current.id(), current.username(), passwordHash,
                    current.role(), current.enabled(), current.createdAt(), LocalDateTime.now()));
        }

        @Override
        public void delete(long id) {
            users.remove(id);
        }

        @Override
        public long countAdmins() {
            return users.values().stream().filter(u -> "admin".equals(u.role()) && u.enabled()).count();
        }
    }
}
