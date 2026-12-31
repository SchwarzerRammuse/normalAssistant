package com.normalassistant.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class PasswordHasherTest {

    private final PasswordHasher hasher = new PasswordHasher();

    @Test
    void shouldHashAndVerifyPassword() {
        String hash1 = hasher.hash("secret123");
        String hash2 = hasher.hash("secret123");

        assertThat(hash1).startsWith("pbkdf2$120000$");
        assertThat(hash1).isNotEqualTo(hash2);
        assertThat(hasher.matches("secret123", hash1)).isTrue();
        assertThat(hasher.matches("wrong", hash1)).isFalse();
    }

    @Test
    void shouldRejectMalformedHashOrBlankPassword() {
        assertThat(hasher.matches("secret123", null)).isFalse();
        assertThat(hasher.matches("secret123", "")).isFalse();
        assertThat(hasher.matches("secret123", "plain-text")).isFalse();
        assertThat(hasher.matches("secret123", "pbkdf2$abc$salt$hash")).isFalse();
        assertThatThrownBy(() -> hasher.hash("")).isInstanceOf(IllegalArgumentException.class);
    }
}
