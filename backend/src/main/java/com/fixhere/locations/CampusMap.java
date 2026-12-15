package com.fixhere.locations;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Single current campus map; a new upload increments version. */
@Entity
@Table(name = "campus_map", schema = "fixhere")
public class CampusMap {
    @Id
    @Column(name = "singleton", nullable = false)
    private boolean singleton;

    @Column(nullable = false)
    private int version;

    @Column(name = "file_id", nullable = false)
    private UUID fileId;

    @Column(name = "uploaded_at", nullable = false)
    private Instant uploadedAt;

    @Column(name = "uploaded_by", nullable = false)
    private UUID uploadedBy;

    protected CampusMap() {}

    public CampusMap(boolean singleton, int version, UUID fileId, Instant uploadedAt, UUID uploadedBy) {
        this.singleton = singleton;
        this.version = version;
        this.fileId = fileId;
        this.uploadedAt = uploadedAt;
        this.uploadedBy = uploadedBy;
    }

    public boolean isSingleton() { return singleton; }
    public int getVersion() { return version; }
    public UUID getFileId() { return fileId; }
    public Instant getUploadedAt() { return uploadedAt; }
    public UUID getUploadedBy() { return uploadedBy; }
}
