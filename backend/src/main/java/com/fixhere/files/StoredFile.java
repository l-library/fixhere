package com.fixhere.files;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Metadata only; bytes stay in a non-public storage directory. */
@Entity
@Table(name = "stored_file", schema = "fixhere")
public class StoredFile {
    @Id
    private UUID id;

    @Column(name = "storage_key", nullable = false, unique = true, length = 255)
    private String storageKey;

    @Column(name = "original_name", nullable = false, length = 255)
    private String originalName;

    @Column(name = "media_type", nullable = false, length = 64)
    private String mediaType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "uploader_id", nullable = false)
    private UUID uploaderId;

    @Column(nullable = false)
    private boolean bound;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected StoredFile() {}

    public StoredFile(UUID id, String storageKey, String originalName, String mediaType,
                      long sizeBytes, UUID uploaderId, Instant createdAt) {
        this.id = id;
        this.storageKey = storageKey;
        this.originalName = originalName;
        this.mediaType = mediaType;
        this.sizeBytes = sizeBytes;
        this.uploaderId = uploaderId;
        this.bound = false;
        this.createdAt = createdAt;
    }

    public void markBound() { this.bound = true; }

    public UUID getId() { return id; }
    public String getStorageKey() { return storageKey; }
    public String getOriginalName() { return originalName; }
    public String getMediaType() { return mediaType; }
    public long getSizeBytes() { return sizeBytes; }
    public UUID getUploaderId() { return uploaderId; }
    public boolean isBound() { return bound; }
    public Instant getCreatedAt() { return createdAt; }
}
