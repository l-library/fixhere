-- Account, area and category IDs come from the campus directory (member A).
-- Snapshot the display names so a later rename does not rewrite an old report.
CREATE TABLE fixhere.ticket (
    id uuid PRIMARY KEY,
    reporter_id uuid NOT NULL,
    area_id uuid NOT NULL,
    area_name text NOT NULL,
    category_id uuid NOT NULL,
    category_name text NOT NULL,
    title varchar(80) NOT NULL,
    original_description varchar(2000) NOT NULL CHECK (btrim(original_description) <> ''),
    location_text varchar(200) NOT NULL CHECK (btrim(location_text) <> ''),
    status varchar(32) NOT NULL CHECK (status IN ('UNCLAIMED','IN_PROGRESS','PENDING_ACCEPTANCE','CLOSED')),
    created_at timestamptz NOT NULL
);
CREATE INDEX ticket_mine ON fixhere.ticket (reporter_id, created_at DESC, id DESC);
CREATE INDEX ticket_matching ON fixhere.ticket (area_id, created_at DESC, id DESC) WHERE status <> 'CLOSED';

CREATE TABLE fixhere.ticket_event (
    id uuid PRIMARY KEY,
    ticket_id uuid NOT NULL REFERENCES fixhere.ticket (id),
    operator_id uuid NOT NULL,
    event_type varchar(40) NOT NULL,
    occurred_at timestamptz NOT NULL,
    reason text
);
CREATE INDEX ticket_event_order ON fixhere.ticket_event (ticket_id, occurred_at, id);

CREATE TABLE fixhere.ticket_comment (
    id uuid PRIMARY KEY,
    ticket_id uuid NOT NULL REFERENCES fixhere.ticket (id),
    author_id uuid NOT NULL,
    body varchar(1000) NOT NULL CHECK (btrim(body) <> ''),
    created_at timestamptz NOT NULL
);
CREATE INDEX ticket_comment_order ON fixhere.ticket_comment (ticket_id, created_at, id);

CREATE TABLE fixhere.ticket_follow (
    account_id uuid NOT NULL,
    ticket_id uuid NOT NULL REFERENCES fixhere.ticket (id),
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (account_id, ticket_id)
);
CREATE INDEX ticket_follow_order ON fixhere.ticket_follow (account_id, created_at DESC, ticket_id DESC);
