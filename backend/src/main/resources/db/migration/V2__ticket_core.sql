-- Shared B/C persistence model. Identity, location and file references will be
-- constrained by later migrations when their owning modules exist.
CREATE TABLE fixhere.ticket (
    id uuid PRIMARY KEY,
    reporter_id uuid NOT NULL,
    area_id uuid NOT NULL,
    category_id uuid NOT NULL,
    title varchar(100) NOT NULL CHECK (title ~ '[^[:space:]]'),
    original_description varchar(5000) NOT NULL CHECK (original_description ~ '[^[:space:]]'),
    description varchar(5000) NOT NULL CHECK (description ~ '[^[:space:]]'),
    location_text varchar(300) NOT NULL CHECK (location_text ~ '[^[:space:]]'),
    status varchar(32) NOT NULL CHECK (status IN ('UNCLAIMED', 'IN_PROGRESS', 'PENDING_ACCEPTANCE', 'CLOSED')),
    priority varchar(16) NOT NULL CHECK (priority IN ('LOW', 'NORMAL', 'HIGH')),
    assignee_id uuid,
    pending_repair_result_id uuid,
    version bigint NOT NULL CHECK (version >= 0),
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    CONSTRAINT ticket_assignee_matches_status CHECK (
        (status = 'UNCLAIMED' AND assignee_id IS NULL)
        OR (status <> 'UNCLAIMED' AND assignee_id IS NOT NULL)
    ),
    CONSTRAINT ticket_pending_result_matches_status CHECK (
        (status = 'PENDING_ACCEPTANCE' AND pending_repair_result_id IS NOT NULL)
        OR (status <> 'PENDING_ACCEPTANCE' AND pending_repair_result_id IS NULL)
    )
);

CREATE TABLE fixhere.repair_result (
    id uuid PRIMARY KEY,
    ticket_id uuid NOT NULL REFERENCES fixhere.ticket(id),
    submitted_by_id uuid NOT NULL,
    description varchar(5000) NOT NULL CHECK (description ~ '[^[:space:]]'),
    created_at timestamptz NOT NULL,
    UNIQUE (ticket_id, id)
);

-- The composite key prevents a ticket from pointing at another ticket's result.
-- Deferral allows the new result and the ticket pointer to be flushed in either
-- order, while still checking the complete transaction before commit.
ALTER TABLE fixhere.ticket ADD CONSTRAINT ticket_pending_result_belongs_to_ticket
    FOREIGN KEY (id, pending_repair_result_id)
    REFERENCES fixhere.repair_result(ticket_id, id)
    DEFERRABLE INITIALLY DEFERRED;

CREATE TABLE fixhere.ticket_event (
    id uuid PRIMARY KEY,
    ticket_id uuid NOT NULL REFERENCES fixhere.ticket(id),
    type varchar(32) NOT NULL CHECK (type IN (
        'SUBMITTED', 'CLAIMED', 'ASSIGNED', 'REASSIGNED',
        'REPAIR_RESULT_SUBMITTED', 'ACCEPTED', 'REJECTED', 'PRIORITY_CHANGED'
    )),
    actor_id uuid NOT NULL,
    occurred_at timestamptz NOT NULL,
    from_status varchar(32) CHECK (from_status IN ('UNCLAIMED', 'IN_PROGRESS', 'PENDING_ACCEPTANCE', 'CLOSED')),
    to_status varchar(32) CHECK (to_status IN ('UNCLAIMED', 'IN_PROGRESS', 'PENDING_ACCEPTANCE', 'CLOSED')),
    previous_assignee_id uuid,
    assignee_id uuid,
    repair_result_id uuid,
    previous_priority varchar(16) CHECK (previous_priority IN ('LOW', 'NORMAL', 'HIGH')),
    priority varchar(16) CHECK (priority IN ('LOW', 'NORMAL', 'HIGH')),
    reason varchar(1000),
    CONSTRAINT ticket_event_result_belongs_to_ticket FOREIGN KEY (ticket_id, repair_result_id)
        REFERENCES fixhere.repair_result(ticket_id, id)
);

CREATE INDEX ticket_reporter_idx ON fixhere.ticket (reporter_id, created_at, id);
CREATE INDEX ticket_pool_idx ON fixhere.ticket (area_id, category_id, created_at, id)
    WHERE status = 'UNCLAIMED';
CREATE INDEX ticket_assignee_status_idx ON fixhere.ticket (assignee_id, status);
CREATE INDEX ticket_area_idx ON fixhere.ticket (area_id, created_at, id);
CREATE INDEX repair_result_history_idx ON fixhere.repair_result (ticket_id, created_at, id);
CREATE INDEX ticket_event_history_idx ON fixhere.ticket_event (ticket_id, occurred_at, id);
