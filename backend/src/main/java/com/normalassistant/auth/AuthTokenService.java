package com.normalassistant.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 无状态 HMAC-SHA256 登录 token：payload 只放 userId 与过期时间，权限每次从数据库读取。 */
@Component
public class AuthTokenService {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final int MIN_SECRET_LENGTH = 16;

    private final byte[] secret;
    private final long ttlSeconds;

    public AuthTokenService(
            @Value("${normalassistant.auth.token-secret:normal-assistant-dev-secret-change-me}") String secret,
            @Value("${normalassistant.auth.token-ttl-hours:168}") long ttlHours) {
        if (secret == null || secret.length() < MIN_SECRET_LENGTH) {
            throw new IllegalArgumentException("normalassistant.auth.token-secret 长度不能少于 16");
        }
        if (ttlHours <= 0) {
            throw new IllegalArgumentException("token-ttl-hours 必须大于 0");
        }
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.ttlSeconds = ttlHours * 3600;
    }

    public String issue(long userId) {
        if (userId <= 0) {
            throw new IllegalArgumentException("userId 必须大于 0");
        }
        long expiresAt = Instant.now().getEpochSecond() + ttlSeconds;
        String payload = userId + ":" + expiresAt;
        String encodedPayload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        return encodedPayload + "." + sign(encodedPayload);
    }

    public Optional<Long> parseUserId(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String[] parts = token.trim().split("\\.");
        if (parts.length != 2) {
            return Optional.empty();
        }
        String payload = parts[0];
        String expectedSignature = sign(payload);
        if (!MessageDigest.isEqual(
                expectedSignature.getBytes(StandardCharsets.UTF_8),
                parts[1].getBytes(StandardCharsets.UTF_8))) {
            return Optional.empty();
        }
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(payload), StandardCharsets.UTF_8);
            String[] fields = decoded.split(":");
            if (fields.length != 2) {
                return Optional.empty();
            }
            long userId = Long.parseLong(fields[0]);
            long expiresAt = Long.parseLong(fields[1]);
            if (userId <= 0 || Instant.now().getEpochSecond() >= expiresAt) {
                return Optional.empty();
            }
            return Optional.of(userId);
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    public long ttlSeconds() {
        return ttlSeconds;
    }

    private String sign(String payload) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret, HMAC_ALGORITHM));
            byte[] signature = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(signature);
        } catch (Exception ex) {
            throw new IllegalStateException("token 签名失败", ex);
        }
    }
}
