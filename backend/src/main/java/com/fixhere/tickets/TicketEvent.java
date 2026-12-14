package com.fixhere.tickets;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.Size;
import org.hibernate.annotations.Immutable;

/** Append-only audit record; workflow services will create the remaining event types. */
@Entity
@Immutable
@Table(name = "ticket_event", schema = "fixhere")
public class TicketEvent {
    @Id
    private UUID id;

    @Column(nullable = false, updatable = false)
    private UUID ticketId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 32)
    private TicketEventType type;

    @Column(nullable = false, updatable = false)
    private UUID actorId;

    @Column(nullable = false, updatable = false)
    private Instant occurredAt;

    @Enumerated(EnumType.STRING)
    @Column(updatable = false, length = 32)
    private TicketStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(updatable = false, length = 32)
    private TicketStatus toStatus;

    @Column(updatable = false)
    private UUID previousAssigneeId;

    @Column(updatable = false)
    private UUID assigneeId;

    @Column(updatable = false)
    private UUID repairResultId;

    @Enumerated(EnumType.STRING)
    @Column(updatable = false, length = 16)
    private TicketPriority previousPriority;

    @Enumerated(EnumType.STRING)
    @Column(updatable = false, length = 16)
    private TicketPriority priority;

    @Size(max = 1000)
    @Column(updatable = false, length = 1000)
    private String reason;

    protected TicketEvent() {}

    public static TicketEvent submitted(Ticket ticket) {
        TicketEvent event = new TicketEvent();
        event.id = UUID.randomUUID();
        event.ticketId = ticket.getId();
        event.type = TicketEventType.SUBMITTED;
        event.actorId = ticket.getReporterId();
        event.occurredAt = ticket.getCreatedAt();
        event.toStatus = TicketStatus.UNCLAIMED;
        event.priority = TicketPriority.NORMAL;
        return event;
    }

    public UUID getId() { return id; }
    public UUID getTicketId() { return ticketId; }
    public TicketEventType getType() { return type; }
    public UUID getActorId() { return actorId; }
    public Instant getOccurredAt() { return occurredAt; }
    public TicketStatus getFromStatus() { return fromStatus; }
    public TicketStatus getToStatus() { return toStatus; }
    public UUID getPreviousAssigneeId() { return previousAssigneeId; }
    public UUID getAssigneeId() { return assigneeId; }
    public UUID getRepairResultId() { return repairResultId; }
    public TicketPriority getPreviousPriority() { return previousPriority; }
    public TicketPriority getPriority() { return priority; }
    public String getReason() { return reason; }
}
