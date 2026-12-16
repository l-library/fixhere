package com.fixhere.tickets;

import com.fixhere.files.FileStorageService;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Shared ticket_attachment reads and binding; permission checks stay with the owning flow. */
@Component
class TicketAttachments {
    enum OwnerKind { TICKET, COMMENT, REPAIR_RESULT }

    private final JdbcClient jdbc;
    private final FileStorageService files;

    TicketAttachments(JdbcClient jdbc, FileStorageService files) {
        this.jdbc = jdbc;
        this.files = files;
    }

    List<UUID> forOwner(OwnerKind kind, UUID ownerId) {
        return jdbc.sql("""
                select file_id from fixhere.ticket_attachment
                 where owner_kind = ? and owner_id = ?
                 order by created_at, file_id
                """).params(kind.name(), ownerId).query(UUID.class).list();
    }

    void bind(OwnerKind kind, UUID ticketId, UUID ownerId, List<UUID> fileIds, UUID actorId) {
        if (fileIds == null || fileIds.isEmpty()) return;
        files.bindFiles(fileIds, actorId);
        Timestamp createdAt = Timestamp.from(Instant.now());
        for (UUID fileId : fileIds) {
            jdbc.sql("""
                    insert into fixhere.ticket_attachment
                        (file_id, ticket_id, owner_kind, owner_id, created_at)
                    values (?, ?, ?, ?, ?)
                    """).params(fileId, ticketId, kind.name(), ownerId, createdAt).update();
        }
    }

    boolean belongsTo(UUID ticketId, UUID fileId) {
        return jdbc.sql("""
                select exists(
                    select 1 from fixhere.ticket_attachment ta
                     where ta.file_id = ? and ta.ticket_id = ?
                       and ((ta.owner_kind = 'TICKET' and ta.owner_id = ?)
                         or (ta.owner_kind = 'COMMENT' and exists(
                                select 1 from fixhere.ticket_comment c
                                 where c.id = ta.owner_id and c.ticket_id = ta.ticket_id))
                         or (ta.owner_kind = 'REPAIR_RESULT' and exists(
                                select 1 from fixhere.repair_result r
                                 where r.id = ta.owner_id and r.ticket_id = ta.ticket_id)))
                )
                """).params(fileId, ticketId, ticketId).query(Boolean.class).single();
    }
}
