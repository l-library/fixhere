package com.fixhere.report;

import static com.fixhere.report.ReportDirectory.*;
import static com.fixhere.report.ReportDtos.*;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ReportService {
    private final Optional<ReportDirectory> directory;
    private final TicketRepository tickets;
    private final JdbcClient jdbc;
    private final ReportSuggestions suggestions;

    ReportService(Optional<ReportDirectory> directory, TicketRepository tickets, JdbcClient jdbc,
                  ReportSuggestions suggestions) {
        this.directory = directory;
        this.tickets = tickets;
        this.jdbc = jdbc;
        this.suggestions = suggestions;
    }

    private Reporter resolve(Authentication session) {
        return directory.orElseThrow(() -> new ReportFailure(HttpStatus.SERVICE_UNAVAILABLE, "DIRECTORY_UNAVAILABLE"))
                .resolve(session).orElseThrow(() -> new ReportFailure(HttpStatus.FORBIDDEN, "ACCESS_DENIED"));
    }

    private static Area area(Reporter reporter, UUID id) {
        return reporter.areas().stream().filter(a -> a.id().equals(id)).findFirst()
                .orElseThrow(() -> ReportFailure.invalid("areaId"));
    }

    private static PageRequest pageRequest(int page, int size) {
        if (size < 1 || size > 100) throw ReportFailure.invalid("size");
        if (page < 0 || (long) size * page > Integer.MAX_VALUE) throw ReportFailure.invalid("page");
        return PageRequest.of(page, size);
    }

    Options options(Authentication session) {
        var reporter = resolve(session);
        return new Options(reporter.areas().stream().map(a -> new Choice(a.id(), a.name())).toList(),
                reporter.categories().stream().map(c -> new Choice(c.id(), c.name())).toList());
    }

    @Transactional
    public OwnTicket submit(Authentication session, Submission form) {
        var reporter = resolve(session);
        var area = area(reporter, form.areaId());
        var category = reporter.categories().stream().filter(c -> c.id().equals(form.categoryId())).findFirst()
                .orElseThrow(() -> ReportFailure.invalid("categoryId"));
        var ticket = tickets.saveAndFlush(new Ticket(reporter.accountId(), area, category, form));
        jdbc.sql("""
                insert into fixhere.ticket_event(id, ticket_id, operator_id, event_type, occurred_at)
                values (?, ?, ?, 'SUBMITTED', ?)
                """).params(UUID.randomUUID(), ticket.id, reporter.accountId(), Timestamp.from(ticket.createdAt)).update();
        return ticket.own();
    }

    ReportPage<OwnTicket> mine(Authentication session, int page, int size) {
        var account = resolve(session).accountId();
        return ReportPage.from(tickets.findByReporterIdOrderByCreatedAtDescIdDesc(account, pageRequest(page, size))
                .map(Ticket::own));
    }

    Detail detail(Authentication session, UUID id) {
        var account = resolve(session).accountId();
        var ticket = tickets.findByIdAndReporterId(id, account).orElseThrow(ReportFailure::missing);
        var comments = jdbc.sql("""
                select id, body, author_id = ? as mine, created_at from fixhere.ticket_comment
                where ticket_id = ? order by created_at, id
                """).params(account, id).query((rs, row) -> new Comment(rs.getObject("id", UUID.class),
                        rs.getString("body"), rs.getBoolean("mine"), rs.getTimestamp("created_at").toInstant())).list();
        return new Detail(ticket.own(), comments);
    }

    @Transactional
    public Comment comment(Authentication session, UUID id, NewComment input) {
        var account = resolve(session).accountId();
        var comment = new Comment(UUID.randomUUID(), input.text().strip(), true, Instant.now());
        int inserted = jdbc.sql("""
                insert into fixhere.ticket_comment (id, ticket_id, author_id, body, created_at)
                select ?, id, reporter_id, ?, ? from fixhere.ticket where id = ? and reporter_id = ?
                """).params(comment.id(), comment.text(), Timestamp.from(comment.createdAt()), id, account).update();
        if (inserted == 0) throw ReportFailure.missing();
        return comment;
    }

    @Transactional
    public void follow(Authentication session, UUID id) {
        var account = resolve(session).accountId();
        if (!tickets.existsById(id)) throw ReportFailure.missing();
        jdbc.sql("""
                insert into fixhere.ticket_follow(account_id, ticket_id) values (?, ?)
                on conflict (account_id, ticket_id) do nothing
                """).params(account, id).update();
    }

    ReportPage<Summary> following(Authentication session, int page, int size) {
        return ReportPage.from(tickets.following(resolve(session).accountId(), pageRequest(page, size))
                .map(Ticket::summary));
    }

    // No transaction is held during remote inference. Manual submission never calls this path.
    Assistance assist(Authentication session, AssistanceRequest form) {
        var reporter = resolve(session);
        var area = area(reporter, form.areaId());
        return suggestions.forReport(form, area, reporter.categories());
    }
}
