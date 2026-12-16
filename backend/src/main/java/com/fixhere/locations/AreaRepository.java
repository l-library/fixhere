package com.fixhere.locations;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface AreaRepository extends JpaRepository<Area, UUID> {
    List<Area> findAllByOrderByNameAsc();

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select a.id from Area a where a.id = :id and a.enabled = true")
    Optional<UUID> lockActiveArea(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Area a where a.id = :id")
    Optional<Area> findForUpdate(@Param("id") UUID id);
}
