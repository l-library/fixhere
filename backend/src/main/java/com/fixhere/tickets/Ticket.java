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

/** Shared model; transactional services must authorize and lock before invoking internal transitions. */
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
        this(reporterId, areaId, categoryId, title, originalDescription, description, locationText, TicketPriority.NORMAL);
    }

    public Ticket(UUID reporterId, UUID areaId, UUID categoryId, String title,
                  String originalDescription, String description, String locationText, TicketPriority priority) {
        this.id = UUID.randomUUID();
        this.reporterId = Objects.requireNonNull(reporterId);
        this.areaId = Objects.requireNonNull(areaId);
        this.categoryId = Objects.requireNonNull(categoryId);
        this.title = title;
        this.originalDescription = originalDescription;
        this.description = description;
        this.locationText = locationText;
        this.status = TicketStatus.UNCLAIMED;
        this.priority = Objects.requireNonNullElse(priority, TicketPriority.NORMAL);
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    // Package-private transitions are not business entry points. The caller must check live
    // authorization, active references and capacity under the A/C lock protocol, and persist
    // the returned event (and any new result) in the same transaction. JPA owns the version;
    // flush before projecting version/updatedAt into a response.
    TicketEvent claim(UUID actorId, long expectedVersion) {
        requireVersion(expectedVersion);
        requireStatus(TicketStatus.UNCLAIMED);
        Objects.requireNonNull(actorId);
        TicketEvent event = new TicketEvent(this, TicketEventType.CLAIMED, actorId,
                TicketStatus.IN_PROGRESS, actorId, null, null);
        status = TicketStatus.IN_PROGRESS;
        assigneeId = actorId;
        return event;
    }

    TicketEvent assign(UUID actorId, UUID targetId, String reason, long expectedVersion) {
        requireVersion(expectedVersion);
        if (status != TicketStatus.UNCLAIMED && status != TicketStatus.IN_PROGRESS) {
            throw new IllegalStateException("Ticket cannot be assigned in its current state.");
        }
        Objects.requireNonNull(actorId);
        Objects.requireNonNull(targetId);
        checkReason(reason, true);
        if (targetId.equals(assigneeId)) {
            throw new IllegalArgumentException("Reassignment requires a different assignee.");
        }
        TicketEventType type = status == TicketStatus.UNCLAIMED
                ? TicketEventType.ASSIGNED : TicketEventType.REASSIGNED;
        TicketEvent event = new TicketEvent(this, type, actorId,
                TicketStatus.IN_PROGRESS, targetId, null, reason);
        status = TicketStatus.IN_PROGRESS;
        assigneeId = targetId;
        return event;
    }

    TicketEvent submitRepairResult(RepairResult result, long expectedVersion) {
        requireVersion(expectedVersion);
        requireStatus(TicketStatus.IN_PROGRESS);
        Objects.requireNonNull(result);
        if (!id.equals(result.getTicketId()) || !assigneeId.equals(result.getSubmittedById())) {
            throw new IllegalArgumentException("Repair result must belong to this ticket and its current assignee.");
        }
        String text = result.getDescription();
        if (text == null || text.isBlank() || text.length() > 5000) {
            throw new IllegalArgumentException("Repair description is required and must not exceed 5000 characters.");
        }
        TicketEvent event = new TicketEvent(this, TicketEventType.REPAIR_RESULT_SUBMITTED,
                result.getSubmittedById(), TicketStatus.PENDING_ACCEPTANCE, assigneeId, result.getId(), null);
        status = TicketStatus.PENDING_ACCEPTANCE;
        pendingRepairResultId = result.getId();
        return event;
    }

    TicketEvent accept(UUID actorId, RepairResult result, String reason, long expectedVersion) {
        requirePendingResult(actorId, result, expectedVersion);
        // A non-reporter can only use the administrator path, which requires a basis.
        // The caller still has to verify that path's role and managed area.
        checkReason(reason, !reporterId.equals(actorId));
        TicketEvent event = new TicketEvent(this, TicketEventType.ACCEPTED, actorId,
                TicketStatus.CLOSED, assigneeId, result.getId(), reason);
        status = TicketStatus.CLOSED;
        pendingRepairResultId = null;
        return event;
    }

    TicketEvent reject(UUID actorId, RepairResult result, String reason, long expectedVersion) {
        requirePendingResult(actorId, result, expectedVersion);
        checkReason(reason, true);
        TicketEvent event = new TicketEvent(this, TicketEventType.REJECTED, actorId,
                TicketStatus.IN_PROGRESS, assigneeId, result.getId(), reason);
        status = TicketStatus.IN_PROGRESS;
        pendingRepairResultId = null;
        return event;
    }

    TicketEvent changePriority(UUID actorId, TicketPriority value, String reason, long expectedVersion) {
        requireVersion(expectedVersion);
        if (status == TicketStatus.CLOSED) throw new IllegalStateException("Closed ticket priority cannot change.");
        Objects.requireNonNull(value);
        checkReason(reason, false);
        TicketEvent event = TicketEvent.priorityChanged(this, actorId, value, reason);
        priority = value;
        touch(); // An explicitly repeated value still records the operation and advances the version.
        return event;
    }

    private void requireVersion(long expectedVersion) {
        if (expectedVersion < 0) {
            throw new IllegalArgumentException("Expected version must not be negative.");
        }
        if (version == null) {
            throw new IllegalStateException("Ticket must be persisted before a workflow transition.");
        }
        if (version != expectedVersion) {
            throw new IllegalStateException("Stale ticket version.");
        }
    }

    private void requireStatus(TicketStatus expected) {
        if (status != expected) {
            throw new IllegalStateException("Ticket is not " + expected + ".");
        }
    }

    private void requirePendingResult(UUID actorId, RepairResult result, long expectedVersion) {
        requireVersion(expectedVersion);
        requireStatus(TicketStatus.PENDING_ACCEPTANCE);
        Objects.requireNonNull(actorId);
        Objects.requireNonNull(result);
        if (!id.equals(result.getTicketId()) || !pendingRepairResultId.equals(result.getId())) {
            throw new IllegalArgumentException("Repair result is not the current pending result.");
        }
        if (actorId.equals(result.getSubmittedById())) {
            throw new IllegalArgumentException("Repair result submitter cannot accept or reject their own result.");
        }
    }

    private static void checkReason(String reason, boolean required) {
        if (required && (reason == null || reason.isBlank())) {
            throw new IllegalArgumentException("A non-blank reason is required.");
        }
        if (reason != null && reason.length() > 1000) {
            throw new IllegalArgumentException("Reason must not exceed 1000 characters.");
        }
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
