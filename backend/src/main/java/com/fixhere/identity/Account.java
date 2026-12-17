package com.fixhere.identity;

import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

/** Controlled local account. Never expose passwordHash outside this package. */
@Entity
@Table(name = "account", schema = "fixhere")
public class Account {
    @Id
    private UUID id;

    @Column(nullable = false, unique = true, length = 64, updatable = false)
    private String username;

    @Column(name = "display_name", nullable = false, length = 100)
    private String displayName;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Column(nullable = false)
    private boolean enabled;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Incremented on password change/reset so sessions carrying an older version are rejected. */
    @Column(name = "credentials_version", nullable = false)
    private long credentialsVersion;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "account_role", schema = "fixhere", joinColumns = @JoinColumn(name = "account_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 32)
    private Set<Role> roles = new HashSet<>();

    protected Account() {}

    public Account(UUID id, String username, String displayName, String passwordHash,
                   boolean enabled, Instant createdAt, Instant updatedAt, Collection<Role> roles) {
        this(id, username, displayName, passwordHash, enabled, createdAt, updatedAt, 0L, roles);
    }

    public Account(UUID id, String username, String displayName, String passwordHash,
                   boolean enabled, Instant createdAt, Instant updatedAt, long credentialsVersion,
                   Collection<Role> roles) {
        this.id = id;
        this.username = username;
        this.displayName = displayName;
        this.passwordHash = passwordHash;
        this.enabled = enabled;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.credentialsVersion = credentialsVersion;
        this.roles.addAll(roles);
    }

    public void replaceRoles(Collection<Role> newRoles) {
        roles.clear();
        roles.addAll(newRoles);
        touch();
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        touch();
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
        touch();
    }

    public void changePassword(String newPasswordHash) {
        this.passwordHash = newPasswordHash;
        this.credentialsVersion += 1;
        touch();
    }

    private void touch() {
        updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getUsername() { return username; }
    public String getDisplayName() { return displayName; }
    public String getPasswordHash() { return passwordHash; }
    public boolean isEnabled() { return enabled; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public long getCredentialsVersion() { return credentialsVersion; }

    /** Unmodifiable snapshot; callers must not mutate entity state through it. */
    public Set<Role> getRoles() { return Set.copyOf(roles); }

    public Set<Role> rolesSnapshot() { return new LinkedHashSet<>(roles); }
}
