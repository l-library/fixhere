package com.fixhere.identity;

import java.util.Collection;
import java.util.UUID;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.User;

/** Authenticated principal carrying the stable account UUID, never a display name. */
public class AccountPrincipal extends User {
    private final UUID accountId;

    public AccountPrincipal(UUID accountId, String username, String passwordHash,
                            Collection<? extends GrantedAuthority> authorities) {
        super(username, passwordHash, authorities);
        this.accountId = accountId;
    }

    public UUID getAccountId() { return accountId; }
}
