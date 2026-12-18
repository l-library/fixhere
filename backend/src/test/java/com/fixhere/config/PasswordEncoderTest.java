package com.fixhere.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import static org.assertj.core.api.Assertions.assertThat;

class PasswordEncoderTest {
    private final PasswordEncoder encoder = new SecurityConfig().passwordEncoder();

    @ParameterizedTest
    @ValueSource(ints = {8, 25, 64})
    void newHashesSupportMultibytePasswordsWithoutTruncation(int length) {
        String password = "密".repeat(length);
        String hash = encoder.encode(password);

        assertThat(hash).startsWith("{pbkdf2@SpringSecurity_v5_8}");
        assertThat(encoder.matches(password, hash)).isTrue();
        assertThat(encoder.matches("密".repeat(length - 1) + "码", hash)).isFalse();
    }

    @Test
    void legacyUnprefixedBCryptHashesRemainUsable() {
        String hash = new BCryptPasswordEncoder().encode("old-password");

        assertThat(encoder.matches("old-password", hash)).isTrue();
        assertThat(encoder.matches("wrong-password", hash)).isFalse();
        assertThat(encoder.matches("密".repeat(64), hash)).isFalse();
    }

    @Test
    void newHashesUseRandomSalts() {
        assertThat(encoder.encode("new-password")).isNotEqualTo(encoder.encode("new-password"));
    }
}
