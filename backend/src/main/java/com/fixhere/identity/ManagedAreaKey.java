package com.fixhere.identity;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/** JPA @IdClass: explicit no-arg constructor and value semantics for portability. */
public class ManagedAreaKey implements Serializable {
    private UUID accountId;
    private UUID areaId;

    public ManagedAreaKey() {}

    public ManagedAreaKey(UUID accountId, UUID areaId) {
        this.accountId = Objects.requireNonNull(accountId);
        this.areaId = Objects.requireNonNull(areaId);
    }

    public UUID getAccountId() { return accountId; }
    public UUID getAreaId() { return areaId; }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof ManagedAreaKey key)) return false;
        return Objects.equals(accountId, key.accountId) && Objects.equals(areaId, key.areaId);
    }

    @Override
    public int hashCode() { return Objects.hash(accountId, areaId); }
}
