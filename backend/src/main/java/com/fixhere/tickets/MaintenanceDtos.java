package com.fixhere.tickets;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

final class MaintenanceDtos {
    private MaintenanceDtos() {}
    private static final String TEXT = "[^\\x00]*";

    record Claim(@NotNull @PositiveOrZero Long expectedVersion) implements ReportDtos.WriteRequest {}
    record Assignment(@NotNull UUID assigneeId, @NotBlank @Size(max = 1000) @Pattern(regexp = TEXT) String reason,
                      @NotNull @PositiveOrZero Long expectedVersion) implements ReportDtos.WriteRequest {}
    record Repair(@NotBlank @Size(max = 5000) @Pattern(regexp = TEXT) String description,
                  @NotNull @PositiveOrZero Long expectedVersion, @Size(max = 0) List<UUID> attachmentIds)
            implements ReportDtos.WriteRequest {}
    enum Decision { ACCEPT, REJECT }
    record Acceptance(@NotNull UUID repairResultId, @NotNull Decision decision,
                      @Size(max = 1000) @Pattern(regexp = TEXT) String reason,
                      @NotNull @PositiveOrZero Long expectedVersion) implements ReportDtos.WriteRequest {}
    record Priority(@NotNull TicketPriority priority, @NotNull @PositiveOrZero Long expectedVersion,
                    @Size(max = 1000) @Pattern(regexp = TEXT) String reason) implements ReportDtos.WriteRequest {}
    record State(UUID id, TicketStatus status, TicketPriority priority, UUID assigneeId,
                 UUID pendingRepairResultId, long version, Instant updatedAt, UUID repairResultId) {
        static State of(Ticket ticket, UUID result) {
            return new State(ticket.getId(), ticket.getStatus(), ticket.getPriority(), ticket.getAssigneeId(),
                    ticket.getPendingRepairResultId(), ticket.getVersion(), ticket.getUpdatedAt(), result);
        }
    }
    record Event(UUID id, UUID ticketId, TicketEventType type, UUID actorId, Instant occurredAt,
                 TicketStatus fromStatus, TicketStatus toStatus, UUID previousAssigneeId, UUID assigneeId,
                 UUID repairResultId, TicketPriority previousPriority, TicketPriority priority, String reason) {
        static Event of(TicketEvent event) {
            return new Event(event.getId(), event.getTicketId(), event.getType(), event.getActorId(),
                    event.getOccurredAt(), event.getFromStatus(), event.getToStatus(), event.getPreviousAssigneeId(),
                    event.getAssigneeId(), event.getRepairResultId(), event.getPreviousPriority(), event.getPriority(), event.getReason());
        }
    }
}
