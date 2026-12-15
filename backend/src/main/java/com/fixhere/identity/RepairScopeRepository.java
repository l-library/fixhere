package com.fixhere.identity;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RepairScopeRepository extends JpaRepository<RepairScope, RepairScopeKey> {
    List<RepairScope> findByAccountId(UUID accountId);

    List<RepairScope> findByAreaIdAndCategoryId(UUID areaId, UUID categoryId);

    @Modifying
    @Query("delete from RepairScope s where s.accountId = :accountId")
    void deleteByAccountId(@Param("accountId") UUID accountId);
}
