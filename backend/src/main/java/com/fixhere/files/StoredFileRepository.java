package com.fixhere.files;

import java.time.Instant;
import java.util.List;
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

    /** Unbound bytes owned by an uploader; scalar sum bypasses the first-level cache. */
    @Query("select coalesce(sum(f.sizeBytes), 0) from StoredFile f "
            + "where f.uploaderId = :uploaderId and f.bound = false")
    long sumUnboundBytes(@Param("uploaderId") UUID uploaderId);

    @Query("select count(f) from StoredFile f where f.uploaderId = :uploaderId and f.bound = false")
    long countUnbound(@Param("uploaderId") UUID uploaderId);

    /** Candidate unbound rows older than the retention cutoff, in a deterministic order. */
    @Query("select f.id from StoredFile f where f.bound = false and f.createdAt < :cutoff "
            + "order by f.createdAt, f.id")
    List<UUID> findExpiredUnboundIds(@Param("cutoff") Instant cutoff);

    @Query("select f.id from StoredFile f where f.bound = false and f.uploaderId = :uploaderId "
            + "and f.createdAt < :cutoff order by f.createdAt, f.id")
    List<UUID> findExpiredUnboundIdsByUploader(@Param("uploaderId") UUID uploaderId,
                                               @Param("cutoff") Instant cutoff);
}
