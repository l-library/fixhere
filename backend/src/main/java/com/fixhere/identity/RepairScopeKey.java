package com.fixhere.identity;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/** JPA @IdClass: explicit no-arg constructor and value semantics for portability. */
public class RepairScopeKey implements Serializable {
    private UUID accountId;
    private UUID areaId;
    private UUID categoryId;

    public RepairScopeKey() {}

    public RepairScopeKey(UUID accountId, UUID areaId, UUID categoryId) {
        this.accountId = Objects.requireNonNull(accountId);
        this.areaId = Objects.requireNonNull(areaId);
        this.categoryId = Objects.requireNonNull(categoryId);
    }

    public UUID getAccountId() { return accountId; }
    public UUID getAreaId() { return areaId; }
    public UUID getCategoryId() { return categoryId; }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof RepairScopeKey key)) return false;
        return Objects.equals(accountId, key.accountId)
                && Objects.equals(areaId, key.areaId)
                && Objects.equals(categoryId, key.categoryId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(accountId, areaId, categoryId);
    }
}
