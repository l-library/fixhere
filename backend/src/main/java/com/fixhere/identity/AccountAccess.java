package com.fixhere.identity;

import java.util.Set;
import java.util.UUID;

/**
 * Minimal authorization projection for C. Empty sets mean no scope, never "all areas".
 * Never carries password hashes, contact details or stale login-time snapshots.
 */
public record AccountAccess(
        UUID accountId,
        Set<Role> roles,
        Set<RepairScopeView> repairScopes,
        Set<UUID> managedAreaIds) {

    public record RepairScopeView(UUID areaId, UUID categoryId) {}
}
