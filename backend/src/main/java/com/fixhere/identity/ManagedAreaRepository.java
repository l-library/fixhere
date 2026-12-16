package com.fixhere.identity;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ManagedAreaRepository extends JpaRepository<ManagedArea, ManagedAreaKey> {
    List<ManagedArea> findByAccountId(UUID accountId);

    @Modifying
    @Query("delete from ManagedArea m where m.accountId = :accountId")
    void deleteByAccountId(@Param("accountId") UUID accountId);
}
