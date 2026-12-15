-- A's ownership: controlled accounts, duties/scopes, service areas, categories,
-- campus map markers, policy singleton and controlled file metadata.
-- V1/V2 are never rewritten; foreign keys to existing B/C rows are added here.

CREATE TABLE fixhere.account (
    id uuid PRIMARY KEY,
    username varchar(64) NOT NULL UNIQUE,
    display_name varchar(100) NOT NULL CHECK (display_name ~ '[^[:space:]]'),
    password_hash varchar(255) NOT NULL,
    enabled boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL
);

CREATE TABLE fixhere.account_role (
    account_id uuid NOT NULL REFERENCES fixhere.account(id),
    role varchar(32) NOT NULL CHECK (role IN ('TECHNICIAN', 'AREA_ADMIN', 'SYSTEM_ADMIN')),
    PRIMARY KEY (account_id, role)
);

CREATE TABLE fixhere.area (
    id uuid PRIMARY KEY,
    name varchar(200) NOT NULL CHECK (name ~ '[^[:space:]]'),
    background varchar(2000),
    enabled boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL
);

CREATE TABLE fixhere.repair_category (
    id uuid PRIMARY KEY,
    name varchar(100) NOT NULL CHECK (name ~ '[^[:space:]]'),
    enabled boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL
);

-- Repairs scopes are strict (area, category) pairs, never a cartesian product.
CREATE TABLE fixhere.repair_scope (
    account_id uuid NOT NULL REFERENCES fixhere.account(id),
    area_id uuid NOT NULL REFERENCES fixhere.area(id),
    category_id uuid NOT NULL REFERENCES fixhere.repair_category(id),
    PRIMARY KEY (account_id, area_id, category_id)
);

CREATE TABLE fixhere.managed_area (
    account_id uuid NOT NULL REFERENCES fixhere.account(id),
    area_id uuid NOT NULL REFERENCES fixhere.area(id),
    PRIMARY KEY (account_id, area_id)
);

CREATE TABLE fixhere.stored_file (
    id uuid PRIMARY KEY,
    storage_key varchar(255) NOT NULL UNIQUE,
    original_name varchar(255) NOT NULL,
    media_type varchar(64) NOT NULL CHECK (media_type IN ('image/jpeg', 'image/png', 'image/webp')),
    size_bytes bigint NOT NULL CHECK (size_bytes > 0 AND size_bytes <= 52428800),
    uploader_id uuid NOT NULL REFERENCES fixhere.account(id),
    bound boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL
);

-- Exactly one campus map is current. A new upload increments version; old markers
-- stay visible but must be re-confirmed against the new image.
CREATE TABLE fixhere.campus_map (
    singleton boolean PRIMARY KEY DEFAULT true CHECK (singleton),
    version integer NOT NULL CHECK (version > 0),
    file_id uuid NOT NULL REFERENCES fixhere.stored_file(id),
    uploaded_at timestamptz NOT NULL,
    uploaded_by uuid NOT NULL REFERENCES fixhere.account(id)
);

CREATE TABLE fixhere.map_marker (
    area_id uuid PRIMARY KEY REFERENCES fixhere.area(id),
    map_version integer NOT NULL,
    x_ratio numeric(6,5) NOT NULL CHECK (x_ratio >= 0 AND x_ratio <= 1),
    y_ratio numeric(6,5) NOT NULL CHECK (y_ratio >= 0 AND y_ratio <= 1),
    confirmed boolean NOT NULL DEFAULT true,
    updated_at timestamptz NOT NULL
);

-- Singleton configuration row: never silently default to 5 if missing.
CREATE TABLE fixhere.repair_policy (
    singleton boolean PRIMARY KEY DEFAULT true CHECK (singleton),
    active_ticket_limit integer NOT NULL CHECK (active_ticket_limit > 0)
);
INSERT INTO fixhere.repair_policy (singleton, active_ticket_limit) VALUES (true, 5);

-- Complete the references deferred by V2. Existing rows are preserved; no cascade.
ALTER TABLE fixhere.ticket ADD CONSTRAINT ticket_reporter_fk
    FOREIGN KEY (reporter_id) REFERENCES fixhere.account(id);
ALTER TABLE fixhere.ticket ADD CONSTRAINT ticket_area_fk
    FOREIGN KEY (area_id) REFERENCES fixhere.area(id);
ALTER TABLE fixhere.ticket ADD CONSTRAINT ticket_category_fk
    FOREIGN KEY (category_id) REFERENCES fixhere.repair_category(id);
ALTER TABLE fixhere.ticket ADD CONSTRAINT ticket_assignee_fk
    FOREIGN KEY (assignee_id) REFERENCES fixhere.account(id);
ALTER TABLE fixhere.repair_result ADD CONSTRAINT repair_result_submitter_fk
    FOREIGN KEY (submitted_by_id) REFERENCES fixhere.account(id);
ALTER TABLE fixhere.ticket_event ADD CONSTRAINT ticket_event_actor_fk
    FOREIGN KEY (actor_id) REFERENCES fixhere.account(id);
ALTER TABLE fixhere.ticket_event ADD CONSTRAINT ticket_event_previous_assignee_fk
    FOREIGN KEY (previous_assignee_id) REFERENCES fixhere.account(id);
ALTER TABLE fixhere.ticket_event ADD CONSTRAINT ticket_event_assignee_fk
    FOREIGN KEY (assignee_id) REFERENCES fixhere.account(id);

CREATE INDEX repair_scope_area_category_idx ON fixhere.repair_scope (area_id, category_id, account_id);
CREATE INDEX managed_area_area_idx ON fixhere.managed_area (area_id, account_id);
CREATE INDEX ticket_event_actor_idx ON fixhere.ticket_event (actor_id, occurred_at, id);
CREATE INDEX stored_file_uploader_idx ON fixhere.stored_file (uploader_id, created_at, id);
