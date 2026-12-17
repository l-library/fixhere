-- A: credential version invalidates sessions after a password change/reset without
-- enumerating HttpSessions. Unbound-file quotas and cleanup reuse stored_file as-is.

ALTER TABLE fixhere.account
    ADD COLUMN credentials_version bigint NOT NULL DEFAULT 0;

CREATE INDEX stored_file_uploader_unbound_idx
    ON fixhere.stored_file (uploader_id, bound, created_at);
