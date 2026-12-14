package com.fixhere.tickets;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.hibernate.annotations.Immutable;

/** Append-only result record, never an authorization or state-transition entry point. */
@Entity
@Immutable
@Table(name = "repair_result", schema = "fixhere")
public class RepairResult {
    @Id
    private UUID id;

    @Column(nullable = false, updatable = false)
    private UUID ticketId;

    @Column(nullable = false, updatable = false)
    private UUID submittedById;

    @NotBlank
    @Size(max = 5000)
    @Column(nullable = false, updatable = false, length = 5000)
    private String description;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected RepairResult() {}

    RepairResult(UUID ticketId, UUID submittedById, String description) {
        this.id = UUID.randomUUID();
        this.ticketId = Objects.requireNonNull(ticketId);
        this.submittedById = Objects.requireNonNull(submittedById);
        this.description = description;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getTicketId() { return ticketId; }
    public UUID getSubmittedById() { return submittedById; }
    public String getDescription() { return description; }
    public Instant getCreatedAt() { return createdAt; }
}
