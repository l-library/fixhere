package com.fixhere.tickets;

import static com.fixhere.tickets.ReportDtos.*;
import static com.fixhere.ai.ReportAssistant.redact;
import static com.fixhere.tickets.TicketAttachments.OwnerKind.REPAIR_RESULT;
import static com.fixhere.tickets.TicketAttachments.OwnerKind.TICKET;

import com.fixhere.tickets.ReportDirectory.RepairScope;
import com.fixhere.tickets.ReportDirectory.Reporter;
import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class TicketViews {
    private final JdbcClient jdbc;
    private final EntityManager entities;
    private final TicketAttachments attachments;

    TicketViews(JdbcClient jdbc, EntityManager entities, TicketAttachments attachments) {
        this.jdbc = jdbc;
        this.entities = entities;
        this.attachments = attachments;
    }

    boolean canComment(Ticket ticket, Reporter viewer) {
        return viewer.accountId().equals(ticket.getReporterId())
                || viewer.accountId().equals(ticket.getAssigneeId())
                || viewer.managedAreaIds().contains(ticket.getAreaId())
                || viewer.repairScopes().contains(new RepairScope(ticket.getAreaId(), ticket.getCategoryId()));
    }

    boolean canRead(Ticket ticket, Reporter viewer) {
        return canComment(ticket, viewer) || jdbc.sql("""
                select exists(select 1 from fixhere.ticket_event
                 where ticket_id = ? and type in ('CLAIMED', 'ASSIGNED', 'REASSIGNED')
                   and (assignee_id = ? or previous_assignee_id = ?))
                """).params(ticket.getId(), viewer.accountId(), viewer.accountId()).query(Boolean.class).single();
    }

    Ticket requireReadable(Ticket ticket, Reporter viewer) {
        if (ticket == null || !canRead(ticket, viewer)) throw ReportFailure.missing();
        return ticket;
    }

    TicketDetail detail(Ticket t, Reporter viewer) {
        Result pending = null;
        Set<UUID> people = new HashSet<>();
        people.add(t.getReporterId());
        people.add(t.getAssigneeId());
        RepairResult result = null;
        if (t.getPendingRepairResultId() != null) {
            result = entities.find(RepairResult.class, t.getPendingRepairResultId());
            people.add(result.getSubmittedById());
        }
        var names = displayNames(people);
        if (result != null) {
            pending = new Result(result.getId(), t.getId(), result.getSubmittedById(),
                    nameOf(names, result.getSubmittedById()), result.getDescription(), result.getCreatedAt(),
                    attachments.forOwner(REPAIR_RESULT, result.getId()));
        }
        Timestamp firstReminder = jdbc.sql("select " + ReminderRules.FIRST_REMINDER_AT
                        + " as first_reminder_at from fixhere.ticket t where t.id = :id")
                .param("id", t.getId()).query((rs, row) -> rs.getTimestamp("first_reminder_at"))
                .optional().orElse(null);
        Instant firstReminderAt = firstReminder == null ? null : firstReminder.toInstant();
        return new TicketDetail(t.getId(), t.getReporterId(), nameOf(names, t.getReporterId()),
                t.getAreaId(), t.getCategoryId(), t.getTitle(), t.getOriginalDescription(), t.getDescription(),
                t.getLocationText(), t.getStatus(), t.getPriority(), t.getAssigneeId(),
                nameOf(names, t.getAssigneeId()), t.getPendingRepairResultId(), t.getVersion(),
                t.getCreatedAt(), t.getUpdatedAt(), firstReminderAt, attachments.forOwner(TICKET, t.getId()), pending,
                viewer.areaName(t.getAreaId()), viewer.categoryName(t.getCategoryId()), canComment(t, viewer));
    }

    Map<UUID, String> displayNames(Collection<UUID> ids) {
        var unique = ids.stream().filter(Objects::nonNull).distinct().toList();
        if (unique.isEmpty()) return Map.of();
        return jdbc.sql("select id, display_name from fixhere.account where id in (:ids)")
                .param("ids", unique)
                .query((rs, row) -> Map.entry(rs.getObject("id", UUID.class), rs.getString("display_name")))
                .list().stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    static String nameOf(Map<UUID, String> names, UUID id) {
        return id == null ? null : names.getOrDefault(id, "未知用户");
    }

    Summary summary(Ticket t, Reporter viewer) {
        boolean following = jdbc.sql("""
                select exists(select 1 from fixhere.ticket_follow where ticket_id = ? and account_id = ?)
                """).params(t.getId(), viewer.accountId()).query(Boolean.class).single();
        return new Summary(t.getId(), t.getAreaId(), t.getCategoryId(), t.getStatus(), t.getPriority(),
                t.getCreatedAt(), t.getUpdatedAt(), redact(t.getTitle()), redact(t.getDescription()), redact(t.getLocationText()),
                viewer.areaName(t.getAreaId()),
                viewer.categoryName(t.getCategoryId()), following);
    }
}
