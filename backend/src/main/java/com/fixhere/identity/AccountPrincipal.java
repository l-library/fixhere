package com.fixhere.identity;

import java.util.Collection;
import java.util.UUID;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.User;

/** Authenticated principal carrying the stable account UUID and credential version. */
public class AccountPrincipal extends User {
    private final UUID accountId;
    private final long credentialsVersion;

    public AccountPrincipal(UUID accountId, String username, String passwordHash,
                            Collection<? extends GrantedAuthority> authorities) {
        this(accountId, username, passwordHash, 0L, authorities);
    }

    public AccountPrincipal(UUID accountId, String username, String passwordHash,
                            long credentialsVersion,
                            Collection<? extends GrantedAuthority> authorities) {
        super(username, passwordHash, authorities);
        this.accountId = accountId;
        this.credentialsVersion = credentialsVersion;
    }

    public UUID getAccountId() { return accountId; }
    public long getCredentialsVersion() { return credentialsVersion; }
}
