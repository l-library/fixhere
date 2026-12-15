package com.fixhere.identity;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Explicit deployer-configured bootstrap admin. No visitor becomes an admin and no
 * password is hard-coded; an absent configuration creates no account at all.
 */
@Component
public class BootstrapAdminRunner implements CommandLineRunner {
    private final AccountRepository accounts;
    private final PasswordEncoder encoder;

    @Value("${fixhere.bootstrap.admin.username:}")
    private String username;

    @Value("${fixhere.bootstrap.admin.password:}")
    private String password;

    @Value("${fixhere.bootstrap.admin.display-name:系统管理员}")
    private String displayName;

    public BootstrapAdminRunner(AccountRepository accounts, PasswordEncoder encoder) {
        this.accounts = accounts;
        this.encoder = encoder;
    }

    @Override
    @Transactional
    public void run(String... args) {
        if (username == null || username.isBlank() || password == null || password.isBlank()) return;
        if (accounts.existsByUsername(username.trim())) return;
        Instant now = Instant.now();
        accounts.save(new Account(UUID.randomUUID(), username.trim(), displayName.trim(),
                encoder.encode(password), true, now, now, List.of(Role.SYSTEM_ADMIN)));
    }
}
