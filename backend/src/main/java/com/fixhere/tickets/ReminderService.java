package com.fixhere.tickets;

import static com.fixhere.tickets.ReportDtos.ReportPage;

import com.fixhere.config.ApiProblemException;
import com.fixhere.tickets.ReminderDtos.Reminder;
import com.fixhere.tickets.ReportDirectory.Reporter;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Overdue reminders are derived from workflow timestamps; no scheduler or mutable reminder state. */
@Service
@Transactional(readOnly = true)
class ReminderService {
    private final ReportDirectory directory;
    private final JdbcClient jdbc;

    ReminderService(ReportDirectory directory, JdbcClient jdbc) {
        this.directory = directory;
        this.jdbc = jdbc;
    }

    ReportPage<Reminder> list(int page, int size) {
        Reporter viewer = directory.resolve(SecurityContextHolder.getContext().getAuthentication())
                .orElseThrow(() -> new ApiProblemException(HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED",
                        "The request is not permitted."));
        int start = TicketLists.offset(page, size);
        Instant now = Instant.now();
        Map<String, Object> values = new HashMap<>();
        values.put("viewer", viewer.accountId());
        values.put("now", Timestamp.from(now));
        String manager = "false";
        if (!viewer.managedAreaIds().isEmpty()) {
            manager = "t.area_id in (:managedAreas)";
            values.put("managedAreas", viewer.managedAreaIds());
        }
        StringBuilder technician = new StringBuilder("(false");
        int i = 0;
        for (var scope : viewer.repairScopes()) {
            technician.append(" or (t.area_id=:scopeArea").append(i)
                    .append(" and t.category_id=:scopeCategory").append(i).append(")");
            values.put("scopeArea" + i, scope.areaId());
            values.put("scopeCategory" + i, scope.categoryId());
            i++;
        }
        technician.append(")");
        String visibility = "("
                + "(t.status='UNCLAIMED' and " + manager + ") or "
                + "(t.status='IN_PROGRESS' and ((t.assignee_id=:viewer and " + technician + ") or " + manager + ")) or "
                + "(t.status='PENDING_ACCEPTANCE' and (t.reporter_id=:viewer or " + manager + ")))";
        String base = """
                with reminder_source as (
                  select t.id, t.title, t.status, t.reporter_id, t.assignee_id,
                         a.name as area_name, c.name as category_name,
                         case
                           when t.status='UNCLAIMED' then t.created_at
                           when t.status='IN_PROGRESS' then coalesce((
                             select max(e.occurred_at) from fixhere.ticket_event e
                             where e.ticket_id=t.id
                               and e.type in ('CLAIMED', 'ASSIGNED', 'REASSIGNED', 'REJECTED')
                           ), t.created_at)
                           when t.status='PENDING_ACCEPTANCE' then r.created_at
                         end as stage_started
                  from fixhere.ticket t
                  join fixhere.area a on a.id=t.area_id and a.enabled
                  join fixhere.repair_category c on c.id=t.category_id and c.enabled
                  left join fixhere.repair_result r on r.id=t.pending_repair_result_id
                  where %s
                ), reminders as (
                  select reminder_source.*,
                         stage_started + case status
                           when 'UNCLAIMED' then interval '1 hour'
                           when 'IN_PROGRESS' then interval '4 hours'
                           when 'PENDING_ACCEPTANCE' then interval '24 hours'
                         end as first_reminder_at
                  from reminder_source
                )
                """.formatted(visibility);
        String due = " where stage_started is not null and first_reminder_at <= :now";
        long total = jdbc.sql(base + "select count(*) from reminders" + due)
                .params(values).query(Long.class).single();
        var items = jdbc.sql(base + """
                select id, title, area_name, category_name, status, stage_started, first_reminder_at
                from reminders
                """ + due + " order by first_reminder_at asc, id asc limit :size offset :start")
                .params(values).param("size", size).param("start", start)
                .query((rs, row) -> {
                    TicketStatus status = TicketStatus.valueOf(rs.getString("status"));
                    Instant first = rs.getTimestamp("first_reminder_at").toInstant();
                    Duration repeat = switch (status) {
                        case UNCLAIMED -> Duration.ofHours(1);
                        case IN_PROGRESS -> Duration.ofHours(2);
                        case PENDING_ACCEPTANCE -> Duration.ofHours(24);
                        case CLOSED -> throw new IllegalStateException("Closed tickets have no reminders.");
                    };
                    long repeats = Math.max(0, Duration.between(first, now).toSeconds()) / repeat.toSeconds();
                    Instant last = first.plus(repeat.multipliedBy(repeats));
                    return new Reminder(rs.getObject("id", UUID.class), rs.getString("title"),
                            rs.getString("area_name"), rs.getString("category_name"), status,
                            rs.getTimestamp("stage_started").toInstant(), first, last,
                            last.plus(repeat), Math.toIntExact(repeat.toMinutes()));
                }).list();
        return ReportPage.of(items, page, size, total);
    }
}
