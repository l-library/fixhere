package com.fixhere.tickets;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Read side of the shared ticket_attachment table. Binding and download stay with the owning flow. */
@Component
class TicketAttachments {
    enum OwnerKind { TICKET, COMMENT, REPAIR_RESULT }

    private final JdbcClient jdbc;

    TicketAttachments(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<UUID> forOwner(OwnerKind kind, UUID ownerId) {
        return jdbc.sql("""
                select file_id from fixhere.ticket_attachment
                 where owner_kind = ? and owner_id = ?
                 order by created_at, file_id
                """).params(kind.name(), ownerId).query(UUID.class).list();
    }
}
