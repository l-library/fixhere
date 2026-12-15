package com.fixhere.tickets;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.core.Authentication;

/** Resolve live session identity and current grants, never values supplied by the client.
 * Return empty for a revoked account. Only include enabled choices, effective technician
 * pairs and effective area administrator grants, without expanding system administrators.
 */
public interface ReportDirectory {
    Optional<Reporter> resolve(Authentication session);

    /** Join the current write transaction and lock stable account rows before re-reading grants. */
    void lockAccountsForUpdate(Collection<UUID> accountIds);

    /** Called during submission. Lock area, then category for shared read in this transaction.
     * Reject a disabled or missing reference with 400 VALIDATION_FAILED. */
    void lockActiveReferences(UUID areaId, UUID categoryId);

    record Reporter(UUID accountId, List<Area> areas, List<Category> categories,
                    Set<RepairScope> repairScopes, Set<UUID> managedAreaIds) {
        public Reporter(UUID accountId, List<Area> areas, List<Category> categories) {
            this(accountId, areas, categories, Set.of(), Set.of());
        }

        String areaName(UUID id) {
            return areas.stream().filter(a -> a.id().equals(id)).map(Area::name).findFirst().orElse("已停用区域");
        }

        String categoryName(UUID id) {
            return categories.stream().filter(c -> c.id().equals(id)).map(Category::name).findFirst().orElse("已停用类别");
        }
    }

    record RepairScope(UUID areaId, UUID categoryId) {}
    record Area(UUID id, String name, String background) {}
    record Category(UUID id, String name) {}
}
