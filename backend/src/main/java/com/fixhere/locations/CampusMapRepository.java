package com.fixhere.locations;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import jakarta.persistence.LockModeType;

public interface CampusMapRepository extends JpaRepository<CampusMap, Boolean> {
    @Query("select m from CampusMap m where m.singleton = true")
    Optional<CampusMap> findCurrent();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from CampusMap m where m.singleton = true")
    Optional<CampusMap> findForUpdate();
}
