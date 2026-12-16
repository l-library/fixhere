package com.fixhere.identity;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import jakarta.persistence.LockModeType;

public interface RepairPolicyRepository extends JpaRepository<RepairPolicy, Boolean> {
    /** Shared lock: concurrent readers coexist, but a limit change must wait. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select p from RepairPolicy p where p.singleton = true")
    Optional<RepairPolicy> findForShare();

    /** Fresh scalar value even if this transaction previously loaded the policy entity. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select p.activeTicketLimit from RepairPolicy p where p.singleton = true")
    Optional<Integer> lockCurrentLimit();

    /** Exclusive lock for system-admin policy changes. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from RepairPolicy p where p.singleton = true")
    Optional<RepairPolicy> findForUpdate();
}
