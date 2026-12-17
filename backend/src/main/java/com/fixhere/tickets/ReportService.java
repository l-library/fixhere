package com.fixhere.tickets;

import static com.fixhere.tickets.ReportDirectory.*;
import static com.fixhere.tickets.ReportDtos.*;
import static com.fixhere.tickets.TicketAttachments.OwnerKind.COMMENT;
import static com.fixhere.tickets.TicketAttachments.OwnerKind.TICKET;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.MultiValueMap;

@Service
class ReportService {
    private final Optional<ReportDirectory> directory;
    private final TicketRepository tickets;
    private final TicketViews views;
    private final TicketLists lists;
    private final EntityManager entities;
    private final JdbcClient jdbc;
    private final ReportSuggestions suggestions;
    private final TicketAttachments attachments;

    ReportService(Optional<ReportDirectory> directory, TicketRepository tickets, TicketViews views,
                  TicketLists lists, EntityManager entities, JdbcClient jdbc, ReportSuggestions suggestions,
                  TicketAttachments attachments) {
        this.attachments = attachments;
        this.directory = directory;
        this.tickets = tickets;
        this.views = views;
        this.lists = lists;
        this.entities = entities;
        this.jdbc = jdbc;
        this.suggestions = suggestions;
    }

    private ReportDirectory directory() {
        return directory.orElseThrow(() -> new ReportFailure(HttpStatus.SERVICE_UNAVAILABLE, "DIRECTORY_UNAVAILABLE"));
    }

    private Reporter resolve(Authentication session) {
        return directory().resolve(session).orElseThrow(() ->
                new ReportFailure(HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED"));
    }

    private Reporter writer(Authentication session) {
        var account = resolve(session).accountId();
        directory().lockAccountsForUpdate(List.of(account));
        var current = resolve(session);
        if (!current.accountId().equals(account)) {
            throw new ReportFailure(HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED");
        }
        return current;
    }

    void checkSession(Authentication session) {
        resolve(session);
    }

    private static Area area(Reporter reporter, UUID id) {
        return reporter.areas().stream().filter(a -> a.id().equals(id)).findFirst()
                .orElseThrow(() -> ReportFailure.invalid("areaId"));
    }

    Options options(Authentication session) {
        var reporter = resolve(session);
        return new Options(reporter.areas().stream().map(a -> new Choice(a.id(), a.name())).toList(),
                reporter.categories().stream().map(c -> new Choice(c.id(), c.name())).toList());
    }

    @Transactional
    public TicketDetail submit(Authentication session, Submission form) {
        var reporter = writer(session);
        area(reporter, form.areaId());
        if (reporter.categories().stream().noneMatch(c -> c.id().equals(form.categoryId()))) {
            throw ReportFailure.invalid("categoryId");
        }
        directory().lockActiveReferences(form.areaId(), form.categoryId());
        var ticket = tickets.save(new Ticket(reporter.accountId(), form.areaId(), form.categoryId(),
                form.title().strip(), form.originalDescription(), form.description(), form.locationText().strip(), form.priority()));
        entities.flush();
        entities.persist(TicketEvent.submitted(ticket));
        entities.flush();
        attachments.bind(TICKET, ticket.getId(), ticket.getId(), form.attachmentIds(), reporter.accountId());
        return views.detail(ticket, reporter);
    }

    ReportPage<TicketListItem> mine(Authentication session, MultiValueMap<String, String> query) {
        return lists.mine(resolve(session), query);
    }

    private Ticket ticket(UUID id) {
        return tickets.findById(id).orElseThrow(ReportFailure::missing);
    }

    private Ticket readable(UUID id, Reporter viewer) {
        return views.requireReadable(ticket(id), viewer);
    }

    @Transactional(readOnly = true)
    public TicketDetail detail(Authentication session, UUID id) {
        var viewer = resolve(session);
        return views.detail(readable(id, viewer), viewer);
    }

    @Transactional(readOnly = true)
    public ReportPage<Comment> comments(Authentication session, UUID id, int page, int size) {
        var viewer = resolve(session);
        readable(id, viewer);
        int offset = TicketLists.offset(page, size);
        long count = jdbc.sql("select count(*) from fixhere.ticket_comment where ticket_id = ?")
                .param(id).query(Long.class).single();
        // Include only the pictures owned by each comment on this page, in one query.
        var items = jdbc.sql("""
                select c.id, c.author_id, a.display_name as author_name, c.content, c.created_at,
                       array(select a.file_id from fixhere.ticket_attachment a
                             where a.ticket_id=c.ticket_id and a.owner_kind='COMMENT' and a.owner_id=c.id
                             order by a.created_at, a.file_id) as photos
                from fixhere.ticket_comment c left join fixhere.account a on a.id=c.author_id
                where c.ticket_id = ? order by c.created_at, c.id limit ? offset ?
                """).params(id, size, offset).query((rs, row) -> {
            UUID author = rs.getObject("author_id", UUID.class);
            String authorName = rs.getString("author_name");
            return new Comment(rs.getObject("id", UUID.class), id, author,
                    authorName == null ? "未知用户" : authorName, rs.getString("content"),
                    rs.getTimestamp("created_at").toInstant(), List.of((UUID[]) rs.getArray("photos").getArray()),
                    viewer.accountId().equals(author));
        }).list();
        return ReportPage.of(items, page, size, count);
    }

    @Transactional
    public Comment comment(Authentication session, UUID id, NewComment input) {
        var viewer = writer(session);
        var ticket = entities.find(Ticket.class, id, LockModeType.PESSIMISTIC_READ);
        views.requireReadable(ticket, viewer);
        if (!views.canComment(ticket, viewer)) {
            throw new ReportFailure(HttpStatus.FORBIDDEN, "ACCESS_DENIED");
        }
        var commentId = UUID.randomUUID();
        var content = input.content().strip();
        var createdAt = Instant.now();
        jdbc.sql("""
                insert into fixhere.ticket_comment (id, ticket_id, author_id, content, created_at)
                values (?, ?, ?, ?, ?)
                """).params(commentId, id, viewer.accountId(), content, Timestamp.from(createdAt)).update();
        attachments.bind(COMMENT, id, commentId, input.attachmentIds(), viewer.accountId());
        List<UUID> photos = input.attachmentIds() == null || input.attachmentIds().isEmpty()
                ? List.of() : attachments.forOwner(COMMENT, commentId);
        var names = views.displayNames(List.of(viewer.accountId()));
        return new Comment(commentId, id, viewer.accountId(), TicketViews.nameOf(names, viewer.accountId()),
                content, createdAt, photos, true);
    }

    @Transactional
    public void follow(Authentication session, UUID id, boolean following) {
        var account = writer(session).accountId();
        ticket(id);
        if (following) {
            jdbc.sql("""
                    insert into fixhere.ticket_follow(account_id, ticket_id) values (?, ?)
                    on conflict (account_id, ticket_id) do nothing
                    """).params(account, id).update();
        } else {
            jdbc.sql("delete from fixhere.ticket_follow where account_id = ? and ticket_id = ?")
                    .params(account, id).update();
        }
    }

    ReportPage<Summary> summaries(Authentication session, MultiValueMap<String, String> query) {
        return lists.summaries(resolve(session), query);
    }

    Summary summary(Authentication session, UUID id) {
        var viewer = resolve(session);
        return views.summary(ticket(id), viewer);
    }

    // No transaction is held during remote inference. Manual submission never calls this path.
    Assistance assist(Authentication session, AssistanceRequest form) {
        var reporter = resolve(session);
        return suggestions.forReport(form, area(reporter, form.areaId()), reporter);
    }
}
