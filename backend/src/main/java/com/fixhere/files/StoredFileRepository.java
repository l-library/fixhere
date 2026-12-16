package com.fixhere.files;

import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StoredFileRepository extends JpaRepository<StoredFile, UUID> {

    /**
     * Pessimistic write lock on the file row, held to commit. The caller must already
     * be in the enclosing write transaction; multi-file binds lock in ascending fileId
     * order (enforced by FileStorageService) to avoid deadlocks with other flows.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from StoredFile f where f.id = :id")
    Optional<StoredFile> lockOne(@Param("id") UUID id);
}
