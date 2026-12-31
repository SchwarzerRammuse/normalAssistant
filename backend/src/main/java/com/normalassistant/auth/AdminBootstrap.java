package com.normalassistant.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** 首次启动且系统没有管理员时创建引导管理员账号，避免无法进入管理端。 */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final UserRepository userRepository;
    private final PasswordHasher passwordHasher;
    private final String username;
    private final String password;

    public AdminBootstrap(
            UserRepository userRepository,
            PasswordHasher passwordHasher,
            @Value("${normalassistant.auth.bootstrap-admin-username:admin}") String username,
            @Value("${normalassistant.auth.bootstrap-admin-password:admin123}") String password) {
        this.userRepository = userRepository;
        this.passwordHasher = passwordHasher;
        this.username = username;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (userRepository.countAdmins() > 0) {
            return;
        }
        if (username == null || username.isBlank() || password == null || password.length() < 6) {
            log.warn("未创建引导管理员：normalassistant.auth.bootstrap-admin-* 配置不合法");
            return;
        }
        if (userRepository.findByUsername(username.trim()).isPresent()) {
            log.warn("未创建引导管理员：用户名 {} 已被普通账号占用", username.trim());
            return;
        }
        long id = userRepository.create(
                username.trim(), passwordHasher.hash(password), UserRecord.ROLE_ADMIN, true);
        log.warn("已创建引导管理员 {}（id={}），请登录后尽快修改默认密码", username.trim(), id);
    }
}
