package com.fixhere.report;

import com.fixhere.report.ai.ReportAssistant.Draft;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

final class ReportDtos {
    private ReportDtos() {}

    record Choice(UUID id, String name) {}
    record Options(List<Choice> areas, List<Choice> categories) {}
    record Csrf(String headerName, String token) {}

    record Submission(@NotNull UUID areaId, @NotNull UUID categoryId, @Size(max = 80) String title,
                      @NotBlank @Size(max = 2000) String originalDescription,
                      @NotBlank @Size(max = 200) String locationText) {}
    record AssistanceRequest(@NotNull UUID areaId, @NotBlank @Size(max = 2000) String originalDescription,
                             @Size(max = 200) String locationText) {}
    record NewComment(@NotBlank @Size(max = 1000) String text) {}

    record OwnTicket(UUID id, UUID areaId, String areaName, UUID categoryId, String categoryName,
                     String title, String originalDescription, String locationText, Ticket.Status status, Instant createdAt) {}
    record Comment(UUID id, String text, boolean mine, Instant createdAt) {}
    record Detail(OwnTicket ticket, List<Comment> comments) {}
    // Separate projection: a follow never reveals user-provided text, comments or identities.
    record Summary(UUID id, String areaName, String categoryName, Ticket.Status status, Instant createdAt) {}
    record Match(Summary ticket, String reason) {}
    record Assistance(boolean available, Draft draft, String locationHint, List<Match> matches,
                      boolean matchingAvailable) {}
    record ReportPage<T>(List<T> items, int page, int size, long totalElements, int totalPages) {
        static <T> ReportPage<T> from(org.springframework.data.domain.Page<T> page) {
            return new ReportPage<>(page.getContent(), page.getNumber(), page.getSize(),
                    page.getTotalElements(), page.getTotalPages());
        }
    }
}
