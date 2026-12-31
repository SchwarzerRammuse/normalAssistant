package com.normalassistant.auth;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

/** 注册、登录、当前用户与管理员用户管理。 */
@Service
public class AuthService {

    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[A-Za-z0-9_\\-\\u4e00-\\u9fa5]{3,32}$");
    private static final int MIN_PASSWORD_LENGTH = 6;

    private final UserRepository userRepository;
    private final PasswordHasher passwordHasher;
    private final AuthTokenService tokenService;

    public AuthService(
            UserRepository userRepository,
            PasswordHasher passwordHasher,
            AuthTokenService tokenService) {
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository 不能为空");
        this.passwordHasher = Objects.requireNonNull(passwordHasher, "passwordHasher 不能为空");
        this.tokenService = Objects.requireNonNull(tokenService, "tokenService 不能为空");
    }

    public AuthSession register(String username, String password) {
        String normalizedUsername = validateUsername(username);
        validatePassword(password);
        if (userRepository.findByUsername(normalizedUsername).isPresent()) {
            throw new AuthException(AuthException.Kind.CONFLICT, "用户名已存在");
        }
        long userId = userRepository.create(
                normalizedUsername,
                passwordHasher.hash(password),
                UserRecord.ROLE_NORMAL,
                true);
        UserRecord user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalStateException("注册后未找到用户: " + userId));
        return sessionFor(user);
    }

    public AuthSession login(String username, String password) {
        if (username == null || username.isBlank() || password == null || password.isEmpty()) {
            throw new AuthException(AuthException.Kind.BAD_REQUEST, "用户名和密码不能为空");
        }
        UserRecord user = userRepository.findByUsername(username.trim())
                .orElseThrow(() -> new AuthException(AuthException.Kind.UNAUTHORIZED, "用户名或密码错误"));
        if (!passwordHasher.matches(password, user.passwordHash())) {
            throw new AuthException(AuthException.Kind.UNAUTHORIZED, "用户名或密码错误");
        }
        if (!user.enabled()) {
            throw new AuthException(AuthException.Kind.FORBIDDEN, "账号已被禁用");
        }
        return sessionFor(user);
    }

    public CurrentUser currentUser(long userId) {
        UserRecord user = userRepository.findById(userId)
                .orElseThrow(() -> new AuthException(AuthException.Kind.UNAUTHORIZED, "登录已失效"));
        if (!user.enabled()) {
            throw new AuthException(AuthException.Kind.FORBIDDEN, "账号已被禁用");
        }
        return new CurrentUser(user.id(), user.username(), user.role());
    }

    public UserView getUserView(long userId) {
        currentUser(userId);
        return UserView.from(userRepository.findById(userId).orElseThrow());
    }

    public void changePassword(long userId, String oldPassword, String newPassword) {
        UserRecord user = userRepository.findById(userId)
                .orElseThrow(() -> new AuthException(AuthException.Kind.UNAUTHORIZED, "登录已失效"));
        if (!passwordHasher.matches(oldPassword, user.passwordHash())) {
            throw new AuthException(AuthException.Kind.BAD_REQUEST, "原密码不正确");
        }
        validatePassword(newPassword);
        userRepository.updatePassword(userId, passwordHasher.hash(newPassword));
    }

    // ---------- 管理员用户管理 ----------

    public List<UserView> listUsers() {
        return userRepository.listAll().stream().map(UserView::from).toList();
    }

    public UserView createUser(String username, String password, String role) {
        String normalizedUsername = validateUsername(username);
        validatePassword(password);
        String normalizedRole = normalizeRole(role);
        if (userRepository.findByUsername(normalizedUsername).isPresent()) {
            throw new AuthException(AuthException.Kind.CONFLICT, "用户名已存在");
        }
        long id = userRepository.create(
                normalizedUsername, passwordHasher.hash(password), normalizedRole, true);
        return UserView.from(userRepository.findById(id).orElseThrow());
    }

    public UserView updateUser(long actorId, long userId, String role, Boolean enabled, String newPassword) {
        UserRecord existing = userRepository.findById(userId)
                .orElseThrow(() -> new AuthException(AuthException.Kind.BAD_REQUEST, "用户不存在: " + userId));
        String targetRole = role == null ? existing.role() : normalizeRole(role);
        boolean targetEnabled = enabled == null ? existing.enabled() : enabled;

        if (existing.isAdmin() && (!UserRecord.ROLE_ADMIN.equals(targetRole) || !targetEnabled)) {
            if (actorId == userId) {
                throw new AuthException(AuthException.Kind.BAD_REQUEST, "不能降级或禁用当前登录管理员");
            }
            if (existing.enabled() && userRepository.countAdmins() <= 1) {
                throw new AuthException(AuthException.Kind.BAD_REQUEST, "至少保留一个启用的管理员");
            }
        }
        userRepository.updateRoleAndStatus(userId, targetRole, targetEnabled);
        if (newPassword != null && !newPassword.isBlank()) {
            validatePassword(newPassword);
            userRepository.updatePassword(userId, passwordHasher.hash(newPassword));
        }
        return UserView.from(userRepository.findById(userId).orElseThrow());
    }

    public void deleteUser(long actorId, long userId) {
        if (actorId == userId) {
            throw new AuthException(AuthException.Kind.BAD_REQUEST, "不能删除当前登录账号");
        }
        UserRecord existing = userRepository.findById(userId)
                .orElseThrow(() -> new AuthException(AuthException.Kind.BAD_REQUEST, "用户不存在: " + userId));
        if (existing.isAdmin() && existing.enabled() && userRepository.countAdmins() <= 1) {
            throw new AuthException(AuthException.Kind.BAD_REQUEST, "至少保留一个启用的管理员");
        }
        userRepository.delete(userId);
    }

    private AuthSession sessionFor(UserRecord user) {
        String token = tokenService.issue(user.id());
        return new AuthSession(token, tokenService.ttlSeconds(), UserView.from(user));
    }

    private static String validateUsername(String username) {
        if (username == null || !USERNAME_PATTERN.matcher(username.trim()).matches()) {
            throw new AuthException(
                    AuthException.Kind.BAD_REQUEST,
                    "用户名需为 3-32 位中文、字母、数字、下划线或连字符");
        }
        return username.trim();
    }

    private static void validatePassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH || password.length() > 128) {
            throw new AuthException(
                    AuthException.Kind.BAD_REQUEST,
                    "密码长度需在 " + MIN_PASSWORD_LENGTH + "-128 位之间");
        }
    }

    private static String normalizeRole(String role) {
        if (role == null) {
            throw new AuthException(AuthException.Kind.BAD_REQUEST, "角色不能为空");
        }
        String value = role.trim().toLowerCase(Locale.ROOT);
        if (!UserRecord.ROLE_ADMIN.equals(value) && !UserRecord.ROLE_NORMAL.equals(value)) {
            throw new AuthException(AuthException.Kind.BAD_REQUEST, "角色只能是 admin 或 normal");
        }
        return value;
    }
}
