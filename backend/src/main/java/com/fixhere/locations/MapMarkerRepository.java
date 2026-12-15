package com.fixhere.locations;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MapMarkerRepository extends JpaRepository<MapMarker, UUID> {
    List<MapMarker> findAll();

    @Modifying
    @Query("update MapMarker m set m.confirmed = false, m.updatedAt = :at where m.mapVersion < :version")
    int markPreviousVersionsUnconfirmed(@Param("version") int version, @Param("at") java.time.Instant at);
}
