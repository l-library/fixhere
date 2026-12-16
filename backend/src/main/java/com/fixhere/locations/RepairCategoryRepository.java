package com.fixhere.locations;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface RepairCategoryRepository extends JpaRepository<RepairCategory, UUID> {
    List<RepairCategory> findAllByOrderByNameAsc();

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select c.id from RepairCategory c where c.id = :id and c.enabled = true")
    Optional<UUID> lockActiveCategory(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from RepairCategory c where c.id = :id")
    Optional<RepairCategory> findForUpdate(@Param("id") UUID id);
}
