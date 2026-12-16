package com.fixhere.tickets;

import static com.fixhere.tickets.ReportDtos.*;

import com.fixhere.tickets.ReportDirectory.RepairScope;
import com.fixhere.tickets.ReportDirectory.Reporter;
import jakarta.persistence.EntityManager;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class TicketViews {
    private final JdbcClient jdbc;
    private final EntityManager entities;

    TicketViews(JdbcClient jdbc, EntityManager entities) {
        this.jdbc = jdbc;
        this.entities = entities;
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
        if (t.getPendingRepairResultId() != null) {
            var result = entities.find(RepairResult.class, t.getPendingRepairResultId());
            pending = new Result(result.getId(), t.getId(), result.getSubmittedById(),
                    result.getDescription(), result.getCreatedAt(), List.of());
        }
        return new TicketDetail(t.getId(), t.getReporterId(), t.getAreaId(), t.getCategoryId(), t.getTitle(),
                t.getOriginalDescription(), t.getDescription(), t.getLocationText(), t.getStatus(), t.getPriority(),
                t.getAssigneeId(), t.getPendingRepairResultId(), t.getVersion(), t.getCreatedAt(), t.getUpdatedAt(),
                List.of(), pending, viewer.areaName(t.getAreaId()), viewer.categoryName(t.getCategoryId()),
                canComment(t, viewer));
    }

    Summary summary(Ticket t, Reporter viewer) {
        boolean following = jdbc.sql("""
                select exists(select 1 from fixhere.ticket_follow where ticket_id = ? and account_id = ?)
                """).params(t.getId(), viewer.accountId()).query(Boolean.class).single();
        return new Summary(t.getId(), t.getAreaId(), t.getCategoryId(), t.getStatus(), t.getPriority(),
                t.getCreatedAt(), t.getUpdatedAt(), null, viewer.areaName(t.getAreaId()),
                viewer.categoryName(t.getCategoryId()), following);
    }
}
