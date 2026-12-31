package com.normalassistant.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class AuthTokenServiceTest {

    @Test
    void shouldIssueAndParseToken() {
        AuthTokenService service = new AuthTokenService("test-secret-0123456789", 2);

        String token = service.issue(42L);

        assertThat(token).contains(".");
        assertThat(service.parseUserId(token)).contains(42L);
        assertThat(service.ttlSeconds()).isEqualTo(7200);
    }

    @Test
    void shouldRejectTamperedOrForeignToken() {
        AuthTokenService service = new AuthTokenService("test-secret-0123456789", 1);
        AuthTokenService other = new AuthTokenService("another-secret-0123456789", 1);
        String token = service.issue(7L);

        assertThat(other.parseUserId(token)).isEmpty();
        assertThat(service.parseUserId(token + "x")).isEmpty();
        assertThat(service.parseUserId(token.substring(0, token.length() - 1))).isEmpty();
        assertThat(service.parseUserId("not-a-token")).isEmpty();
        assertThat(service.parseUserId("")).isEmpty();
        assertThat(service.parseUserId(null)).isEmpty();
    }

    @Test
    void shouldValidateConfigAndUserId() {
        assertThatThrownBy(() -> new AuthTokenService("short", 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AuthTokenService("test-secret-0123456789", 0))
                .isInstanceOf(IllegalArgumentException.class);
        AuthTokenService service = new AuthTokenService("test-secret-0123456789", 1);
        assertThatThrownBy(() -> service.issue(0L)).isInstanceOf(IllegalArgumentException.class);
    }
}
