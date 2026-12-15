-- The ticket and submission event are owned by the shared V2 migration.
CREATE INDEX ticket_matching ON fixhere.ticket (area_id, created_at DESC, id DESC) WHERE status <> 'CLOSED';

CREATE TABLE fixhere.ticket_comment (
    id uuid PRIMARY KEY,
    ticket_id uuid NOT NULL REFERENCES fixhere.ticket (id),
    author_id uuid NOT NULL,
    content varchar(5000) NOT NULL CHECK (content ~ '[^[:space:]]'),
    created_at timestamptz NOT NULL
);
CREATE INDEX ticket_comment_order ON fixhere.ticket_comment (ticket_id, created_at, id);

CREATE TABLE fixhere.ticket_follow (
    account_id uuid NOT NULL,
    ticket_id uuid NOT NULL REFERENCES fixhere.ticket (id),
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (account_id, ticket_id)
);
CREATE INDEX ticket_follow_ticket ON fixhere.ticket_follow (ticket_id);
