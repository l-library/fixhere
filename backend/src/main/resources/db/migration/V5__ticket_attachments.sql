-- Shared attachment bindings for tickets, comments and repair results.
-- File ownership, content validation and single-binding updates stay in stored_file (A).
CREATE TABLE fixhere.ticket_attachment (
    file_id uuid PRIMARY KEY REFERENCES fixhere.stored_file (id),
    ticket_id uuid NOT NULL REFERENCES fixhere.ticket (id),
    owner_kind varchar(16) NOT NULL CHECK (owner_kind IN ('TICKET', 'COMMENT', 'REPAIR_RESULT')),
    owner_id uuid NOT NULL,
    created_at timestamptz NOT NULL
);
CREATE INDEX ticket_attachment_ticket_idx ON fixhere.ticket_attachment (ticket_id);
CREATE INDEX ticket_attachment_owner_idx ON fixhere.ticket_attachment (owner_kind, owner_id);
