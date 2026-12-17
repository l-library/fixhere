package com.fixhere.tickets;

import static com.fixhere.tickets.MaintenanceDtos.*;
import static com.fixhere.tickets.ReportDtos.*;
import static com.fixhere.tickets.TicketAttachments.OwnerKind.REPAIR_RESULT;

import com.fixhere.config.ApiProblemException;
import com.fixhere.files.FileStorageService;
import com.fixhere.identity.AccountAccess;
import com.fixhere.identity.IdentityService;
import com.fixhere.identity.Role;
import com.fixhere.identity.TechnicianOption;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.MultiValueMap;

@Service
@Transactional(readOnly = true)
class MaintenanceService {
    private final IdentityService identity;
    private final ReportDirectory directory;
    private final TicketViews views;
    private final TicketLists lists;
    private final TicketAttachments attachments;
    private final FileStorageService fileStorage;
    private final EntityManager entities;
    private final JdbcClient jdbc;

    MaintenanceService(IdentityService identity, ReportDirectory directory, TicketViews views,
                       TicketLists lists, TicketAttachments attachments, FileStorageService fileStorage,
                       EntityManager entities, JdbcClient jdbc) {
        this.identity = identity;
        this.directory = directory;
        this.views = views;
        this.lists = lists;
        this.attachments = attachments;
        this.fileStorage = fileStorage;
        this.entities = entities;
        this.jdbc = jdbc;
    }

    private enum Operation { CLAIM, ASSIGN, REPAIR, ACCEPT, PRIORITY }
    private record Locked(Ticket ticket, AccountAccess actor, int limit) {}
    record DownloadedAttachment(String originalName, String mediaType, byte[] bytes) {}

    private ReportDirectory.Reporter viewer() {
        return directory.resolve(SecurityContextHolder.getContext().getAuthentication())
                .orElseThrow(() -> error(HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "Please sign in again."));
    }

    private AccountAccess access(UUID id) {
        return identity.findEnabledAccess(id).orElseThrow(() ->
                error(HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "Please sign in again."));
    }

    private Ticket readable(UUID id) {
        return views.requireReadable(entities.find(Ticket.class, id), viewer());
    }

    private static boolean technician(AccountAccess actor, Ticket ticket) {
        return actor.roles().contains(Role.TECHNICIAN) && actor.repairScopes().stream().anyMatch(scope ->
                scope.areaId().equals(ticket.getAreaId()) && scope.categoryId().equals(ticket.getCategoryId()));
    }

    private static boolean manager(AccountAccess actor, UUID area) {
        return actor.roles().contains(Role.AREA_ADMIN) && actor.managedAreaIds().contains(area);
    }

    private static void permission(Operation operation, Ticket ticket, AccountAccess actor) {
        boolean allowed = switch (operation) {
            case CLAIM -> technician(actor, ticket);
            case ASSIGN, PRIORITY -> manager(actor, ticket.getAreaId());
            case REPAIR -> actor.accountId().equals(ticket.getAssigneeId()) && technician(actor, ticket);
            case ACCEPT -> actor.accountId().equals(ticket.getReporterId()) || manager(actor, ticket.getAreaId());
        };
        if (!allowed) throw error(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "This operation is not permitted.");
    }

    /** Snapshot only discovers locks. Never supplement account locks after locking a ticket. */
    private Locked lock(UUID id, UUID target, long expectedVersion, Operation operation) {
        UUID actorId = identity.requireCurrentAccountId();
        Ticket ticket = readable(id);
        permission(operation, ticket, access(actorId));
        long snapshotVersion = ticket.getVersion();
        UUID previous = ticket.getAssigneeId();
        var accounts = new ArrayList<UUID>();
        accounts.add(actorId);
        if (previous != null) accounts.add(previous); // Includes disabled historical assignees.
        if (target != null) accounts.add(target);
        jdbc.sql("set local lock_timeout = '5s'").update();
        int limit = identity.lockActiveTicketLimitForRead();
        identity.lockAccountsForUpdate(accounts);
        AccountAccess actor = access(actorId);
        // References are immutable ticket fields. Priority is not a workflow transition.
        permission(operation, ticket, actor);
        if (operation != Operation.PRIORITY) {
            try {
                identity.lockActiveReferences(ticket.getAreaId(), ticket.getCategoryId());
            } catch (ApiProblemException failure) {
                if (failure.status() != HttpStatus.BAD_REQUEST) throw failure;
                throw conflict("INVALID_TICKET_STATE", "The area or category is disabled; workflow changes are frozen.");
            }
        }
        // find/lock alone can retain the snapshot in the JPA first-level cache.
        entities.refresh(ticket, LockModeType.PESSIMISTIC_WRITE);
        views.requireReadable(ticket, viewer());
        if (operation == Operation.CLAIM && ticket.getStatus() != TicketStatus.UNCLAIMED) {
            throw conflict("TICKET_ALREADY_CLAIMED", "This ticket has already been claimed.");
        }
        if (ticket.getVersion() != snapshotVersion || !Objects.equals(previous, ticket.getAssigneeId())
                || ticket.getVersion() != expectedVersion) {
            throw conflict("STALE_TICKET_VERSION", "The ticket changed. Refresh before trying again.");
        }
        permission(operation, ticket, actor);
        return new Locked(ticket, actor, limit);
    }

    private void capacity(UUID target, int limit) {
        long count = jdbc.sql("""
                select count(*) from fixhere.ticket where assignee_id = ?
                  and status in ('IN_PROGRESS', 'PENDING_ACCEPTANCE')
                """).param(target).query(Long.class).single();
        if (count >= limit) throw conflict("ACTIVE_TICKET_LIMIT_REACHED", "The technician has reached the active ticket limit.");
    }

    private State save(Ticket ticket, TicketEvent event, UUID result) {
        entities.persist(event);
        entities.flush(); // JPA owns version/timestamp; never return the pre-flush projection.
        return State.of(ticket, result);
    }

    @Transactional
    public State claim(UUID id, Claim input) {
        var locked = lock(id, null, input.expectedVersion(), Operation.CLAIM);
        capacity(locked.actor().accountId(), locked.limit());
        return save(locked.ticket(), locked.ticket().claim(locked.actor().accountId(), input.expectedVersion()), null);
    }

    @Transactional
    public State assign(UUID id, Assignment input) {
        var locked = lock(id, input.assigneeId(), input.expectedVersion(), Operation.ASSIGN);
        Ticket ticket = locked.ticket();
        if (ticket.getStatus() != TicketStatus.UNCLAIMED && ticket.getStatus() != TicketStatus.IN_PROGRESS) {
            throw conflict("INVALID_TICKET_STATE", "Only unclaimed or in-progress tickets may be assigned.");
        }
        if (input.assigneeId().equals(ticket.getAssigneeId())) throw ReportFailure.invalid("assigneeId");
        var target = identity.findEnabledAccess(input.assigneeId()).filter(account -> technician(account, ticket))
                .orElseThrow(() -> ReportFailure.invalid("assigneeId"));
        capacity(target.accountId(), locked.limit());
        return save(ticket, ticket.assign(locked.actor().accountId(), target.accountId(), input.reason(), input.expectedVersion()), null);
    }

    @Transactional
    public State repair(UUID id, Repair input) {
        var locked = lock(id, null, input.expectedVersion(), Operation.REPAIR);
        Ticket ticket = locked.ticket();
        state(ticket, TicketStatus.IN_PROGRESS);
        var result = new RepairResult(id, locked.actor().accountId(), input.description());
        entities.persist(result);
        attachments.bind(REPAIR_RESULT, id, result.getId(), input.attachmentIds(), locked.actor().accountId());
        return save(ticket, ticket.submitRepairResult(result, input.expectedVersion()), result.getId());
    }

    @Transactional
    public State accept(UUID id, Acceptance input) {
        var locked = lock(id, null, input.expectedVersion(), Operation.ACCEPT);
        Ticket ticket = locked.ticket();
        state(ticket, TicketStatus.PENDING_ACCEPTANCE);
        if (!input.repairResultId().equals(ticket.getPendingRepairResultId())) {
            throw conflict("INVALID_TICKET_STATE", "The result is not the current pending repair result.");
        }
        RepairResult result = entities.find(RepairResult.class, input.repairResultId());
        if (locked.actor().accountId().equals(result.getSubmittedById())) {
            throw error(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "A submitter cannot accept or reject their own result.");
        }
        boolean reject = input.decision() == Decision.REJECT;
        if ((reject || !ticket.getReporterId().equals(locked.actor().accountId()))
                && (input.reason() == null || input.reason().isBlank())) throw ReportFailure.invalid("reason");
        TicketEvent event = reject
                ? ticket.reject(locked.actor().accountId(), result, input.reason(), input.expectedVersion())
                : ticket.accept(locked.actor().accountId(), result, input.reason(), input.expectedVersion());
        return save(ticket, event, null);
    }

    @Transactional
    public State priority(UUID id, Priority input) {
        var locked = lock(id, null, input.expectedVersion(), Operation.PRIORITY);
        if (locked.ticket().getStatus() == TicketStatus.CLOSED) {
            throw conflict("INVALID_TICKET_STATE", "Closed ticket priority cannot change.");
        }
        return save(locked.ticket(), locked.ticket().changePriority(locked.actor().accountId(), input.priority(),
                input.reason(), input.expectedVersion()), null);
    }

    public ReportPage<TicketListItem> list(String view, MultiValueMap<String, String> query) {
        return lists.business(viewer(), query, view);
    }

    public ReportPage<TechnicianOption> candidates(UUID area, UUID category, int page, int size) {
        var actor = access(identity.requireCurrentAccountId());
        if (!manager(actor, area)) throw error(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Area management permission is required.");
        TicketLists.offset(page, size);
        boolean active = jdbc.sql("""
                select exists(select 1 from fixhere.area a, fixhere.repair_category c
                    where a.id=? and c.id=? and a.enabled and c.enabled)
                """).params(area, category).query(Boolean.class).single();
        if (!active) throw ReportFailure.invalid("areaId/categoryId");
        var result = identity.findEligibleTechnicians(area, category,
                PageRequest.of(page, size, Sort.by("displayName", "id")));
        return ReportPage.of(result.getContent(), page, size, result.getTotalElements());
    }

    public ReportPage<Result> results(UUID id, int page, int size) {
        readable(id);
        int offset = TicketLists.offset(page, size);
        long count = entities.createQuery("select count(r) from RepairResult r where r.ticketId=:id", Long.class)
                .setParameter("id", id).getSingleResult();
        var rows = entities.createQuery("select r from RepairResult r where r.ticketId=:id order by r.createdAt, r.id", RepairResult.class)
                .setParameter("id", id).setFirstResult(offset).setMaxResults(size).getResultList();
        var names = views.displayNames(rows.stream().map(RepairResult::getSubmittedById).toList());
        var items = rows.stream()
                .map(r -> new Result(r.getId(), r.getTicketId(), r.getSubmittedById(),
                        TicketViews.nameOf(names, r.getSubmittedById()), r.getDescription(), r.getCreatedAt(),
                        attachments.forOwner(REPAIR_RESULT, r.getId()))).toList();
        return ReportPage.of(items, page, size, count);
    }

    public DownloadedAttachment downloadAttachment(UUID ticketId, UUID fileId) {
        readable(ticketId);
        if (!attachments.belongsTo(ticketId, fileId)) throw ReportFailure.missing();
        var file = fileStorage.requireBoundFile(fileId);
        var path = fileStorage.resolve(file);
        if (!Files.isRegularFile(path)) {
            throw error(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "The stored file is missing.");
        }
        try {
            return new DownloadedAttachment(file.getOriginalName(), file.getMediaType(), Files.readAllBytes(path));
        } catch (IOException failure) {
            throw error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "The stored file could not be read.");
        }
    }

    public ReportPage<Event> events(UUID id, int page, int size) {
        readable(id);
        int offset = TicketLists.offset(page, size);
        long count = entities.createQuery("select count(e) from TicketEvent e where e.ticketId=:id", Long.class)
                .setParameter("id", id).getSingleResult();
        var rows = entities.createQuery("select e from TicketEvent e where e.ticketId=:id order by e.occurredAt, e.id", TicketEvent.class)
                .setParameter("id", id).setFirstResult(offset).setMaxResults(size).getResultList();
        var people = new ArrayList<UUID>();
        rows.forEach(event -> {
            people.add(event.getActorId());
            people.add(event.getAssigneeId());
            people.add(event.getPreviousAssigneeId());
        });
        var names = views.displayNames(people);
        var items = rows.stream().map(event -> Event.of(event, names)).toList();
        return ReportPage.of(items, page, size, count);
    }

    private static void state(Ticket ticket, TicketStatus expected) {
        if (ticket.getStatus() != expected) throw conflict("INVALID_TICKET_STATE", "The ticket is not in the required state.");
    }
    private static ApiProblemException conflict(String code, String detail) { return error(HttpStatus.CONFLICT, code, detail); }
    private static ApiProblemException error(HttpStatus status, String code, String detail) { return new ApiProblemException(status, code, detail); }
}
