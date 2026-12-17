package com.fixhere.tickets;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fixhere.ai.ReportAssistant.Draft;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

final class ReportDtos {
    private ReportDtos() {}

    // PostgreSQL text and varchar cannot store NUL.
    private static final String TEXT = "[^\\x00]*";

    record Choice(UUID id, String name) {}
    record Options(List<Choice> areas, List<Choice> categories) {}
    record Csrf(String headerName, String token) {}

    // Reject unexpected fields (including actor and workflow state).
    interface WriteRequest {
        @JsonAnySetter
        default void rejectField(String key, Object value) {
            throw new IllegalArgumentException("Unsupported field");
        }
    }

    record Submission(@NotNull UUID areaId, @NotNull UUID categoryId, @NotBlank @Pattern(regexp = TEXT) @Size(max = 100) String title,
                      @NotBlank @Pattern(regexp = TEXT) @Size(max = 5000) String originalDescription, @NotBlank @Pattern(regexp = TEXT) @Size(max = 5000) String description,
                      @NotBlank @Pattern(regexp = TEXT) @Size(max = 300) String locationText, TicketPriority priority, @Size(max = 5) List<@NotNull UUID> attachmentIds)
            implements WriteRequest {}
    record AssistanceRequest(@NotNull UUID areaId, @NotBlank @Pattern(regexp = TEXT) @Size(max = 5000) String originalDescription,
                             @Pattern(regexp = TEXT) @Size(max = 300) String locationText) implements WriteRequest {}
    record NewComment(@NotBlank @Pattern(regexp = TEXT) @Size(max = 5000) String content, @Size(max = 5) List<@NotNull UUID> attachmentIds)
            implements WriteRequest {}

    record TicketListItem(UUID id, String title, UUID areaId, UUID categoryId, TicketStatus status,
                          TicketPriority priority, UUID assigneeId, long version, Instant createdAt, Instant updatedAt,
                          Instant firstReminderAt, String areaName, String categoryName) {}
    record Result(UUID id, UUID ticketId, UUID submittedById, String submittedByName, String description,
                  Instant createdAt, List<UUID> attachmentIds) {}
    record TicketDetail(UUID id, UUID reporterId, String reporterName, UUID areaId, UUID categoryId, String title,
                        String originalDescription, String description, String locationText,
                        TicketStatus status, TicketPriority priority, UUID assigneeId, String assigneeName,
                        UUID pendingRepairResultId, long version, Instant createdAt, Instant updatedAt,
                        Instant firstReminderAt, List<UUID> attachmentIds, Result pendingRepairResult,
                        String areaName, String categoryName, boolean canComment) {}
    record Comment(UUID id, UUID ticketId, UUID authorId, String authorName, String content, Instant createdAt,
                   List<UUID> attachmentIds, boolean mine) {}
    // Public fault information; never include account identities, original input, conversation or attachments.
    record Summary(UUID id, UUID areaId, UUID categoryId, TicketStatus status, TicketPriority priority,
                   Instant createdAt, Instant updatedAt, String title, String description, String locationText, String areaName,
                   String categoryName, boolean following) {}
    record Match(Summary ticket, String reason) {}
    record Assistance(boolean available, Draft draft, String locationHint, List<Match> matches,
                      boolean matchingAvailable) {}
    record ReportPage<T>(List<T> items, int page, int size, long totalElements, int totalPages) {
        static <T> ReportPage<T> of(List<T> items, int page, int size, long total) {
            return new ReportPage<>(items, page, size, total, (int) Math.ceilDiv(total, size));
        }
    }
}
