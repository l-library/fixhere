package com.fixhere.identity;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface AccountRepository extends JpaRepository<Account, UUID> {
    Optional<Account> findByUsername(String username);

    boolean existsByUsername(String username);

    boolean existsByIdAndEnabledTrue(UUID id);

    /** Current credential version of an enabled account; empty when disabled or missing. */
    @Query("select a.credentialsVersion from Account a where a.id = :id and a.enabled = true")
    java.util.Optional<Long> currentCredentialsVersion(@Param("id") UUID id);

    // Scalar queries bypass the persistence context, including cached role collections.
    @Query("select r from Account a join a.roles r where a.id = :id")
    java.util.Set<Role> findCurrentRoles(@Param("id") UUID id);

    /**
     * Pessimistic write lock on the stable account row, including disabled accounts.
     * Caller must already be in a write transaction; the lock is held to commit.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a.id from Account a where a.id = :id")
    Optional<UUID> lockOne(@Param("id") UUID id);

    @Query(value = """
            select distinct new com.fixhere.identity.TechnicianOption(a.id, a.displayName)
            from Account a join a.roles r join RepairScope s on s.accountId = a.id
            where a.enabled = true and r = com.fixhere.identity.Role.TECHNICIAN
              and s.areaId = :areaId and s.categoryId = :categoryId
            """, countQuery = """
            select count(distinct a.id)
            from Account a join a.roles r join RepairScope s on s.accountId = a.id
            where a.enabled = true and r = com.fixhere.identity.Role.TECHNICIAN
              and s.areaId = :areaId and s.categoryId = :categoryId
            """)
    Page<TechnicianOption> findEligibleTechnicians(@Param("areaId") UUID areaId,
                                                   @Param("categoryId") UUID categoryId,
                                                   Pageable pageable);
}
