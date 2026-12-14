package com.fixhere.report;

import com.fixhere.report.ReportDirectory.Area;
import com.fixhere.report.ReportDirectory.Category;
import com.fixhere.report.ReportDtos.OwnTicket;
import com.fixhere.report.ReportDtos.Submission;
import com.fixhere.report.ReportDtos.Summary;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(schema = "fixhere", name = "ticket")
class Ticket {
    enum Status { UNCLAIMED, IN_PROGRESS, PENDING_ACCEPTANCE, CLOSED }

    @Id @GeneratedValue(strategy = GenerationType.UUID)
    UUID id;
    UUID reporterId;
    UUID areaId;
    String areaName;
    UUID categoryId;
    String categoryName;
    String title;
    String originalDescription;
    String locationText;
    @Enumerated(EnumType.STRING)
    Status status;
    Instant createdAt;

    protected Ticket() {}

    Ticket(UUID reporterId, Area area, Category category, Submission form) {
        this.reporterId = reporterId;
        areaId = area.id();
        areaName = area.name();
        categoryId = category.id();
        categoryName = category.name();
        title = form.title() == null ? "" : form.title().strip();
        originalDescription = form.originalDescription();
        locationText = form.locationText().strip();
        status = Status.UNCLAIMED;
        createdAt = Instant.now();
    }

    OwnTicket own() {
        return new OwnTicket(id, areaId, areaName, categoryId, categoryName,
                title, originalDescription, locationText, status, createdAt);
    }

    Summary summary() {
        return new Summary(id, areaName, categoryName, status, createdAt);
    }
}
