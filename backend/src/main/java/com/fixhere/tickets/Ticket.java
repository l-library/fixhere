package com.fixhere.tickets;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Shared persistence model; authorization and workflow belong in transactional services. */
@Entity
@Table(name = "ticket", schema = "fixhere")
public class Ticket {
    @Id
    private UUID id;

    @Column(nullable = false, updatable = false)
    private UUID reporterId;

    @Column(nullable = false, updatable = false)
    private UUID areaId;

    @Column(nullable = false, updatable = false)
    private UUID categoryId;

    @NotBlank
    @Size(max = 100)
    @Column(nullable = false, updatable = false, length = 100)
    private String title;

    @NotBlank
    @Size(max = 5000)
    @Column(nullable = false, updatable = false, length = 5000)
    private String originalDescription;

    @NotBlank
    @Size(max = 5000)
    @Column(nullable = false, updatable = false, length = 5000)
    private String description;

    @NotBlank
    @Size(max = 300)
    @Column(nullable = false, updatable = false, length = 300)
    private String locationText;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private TicketStatus status;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private TicketPriority priority;

    private UUID assigneeId;
    private UUID pendingRepairResultId;

    @Version
    @Column(nullable = false)
    private Long version;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    protected Ticket() {}

    public Ticket(UUID reporterId, UUID areaId, UUID categoryId, String title,
                  String originalDescription, String description, String locationText) {
        this.id = UUID.randomUUID();
        this.reporterId = Objects.requireNonNull(reporterId);
        this.areaId = Objects.requireNonNull(areaId);
        this.categoryId = Objects.requireNonNull(categoryId);
        this.title = title;
        this.originalDescription = originalDescription;
        this.description = description;
        this.locationText = locationText;
        this.status = TicketStatus.UNCLAIMED;
        this.priority = TicketPriority.NORMAL;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    @PreUpdate
    void touch() {
        updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getReporterId() { return reporterId; }
    public UUID getAreaId() { return areaId; }
    public UUID getCategoryId() { return categoryId; }
    public String getTitle() { return title; }
    public String getOriginalDescription() { return originalDescription; }
    public String getDescription() { return description; }
    public String getLocationText() { return locationText; }
    public TicketStatus getStatus() { return status; }
    public TicketPriority getPriority() { return priority; }
    public UUID getAssigneeId() { return assigneeId; }
    public UUID getPendingRepairResultId() { return pendingRepairResultId; }
    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
