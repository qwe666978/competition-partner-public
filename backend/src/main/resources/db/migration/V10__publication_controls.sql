ALTER TABLE competition_scopes
    ADD COLUMN publication_version BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_publication_version CHECK (publication_version>=0);

CREATE TABLE competition_publication_events (
    id BIGINT NOT NULL AUTO_INCREMENT,
    scope_id BIGINT NOT NULL,
    revision_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    action VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    from_status VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    to_status VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    version BIGINT NOT NULL,
    reason VARCHAR(1000) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY(id),
    UNIQUE KEY uq_publication_event_version(scope_id,version),
    CONSTRAINT fk_publication_event_revision FOREIGN KEY(revision_id,scope_id) REFERENCES competition_revisions(id,scope_id),
    CONSTRAINT fk_publication_event_actor FOREIGN KEY(actor_id) REFERENCES users(id),
    CONSTRAINT ck_publication_event CHECK (
      (action='ARCHIVED' AND from_status IN ('PUBLISHED','SUSPENDED') AND to_status='ARCHIVED')
      OR (action='RELEASED' AND from_status='ARCHIVED' AND to_status='SUSPENDED')),
    CONSTRAINT ck_publication_event_version CHECK (version>0),
    CONSTRAINT ck_publication_reason CHECK (CHAR_LENGTH(reason)>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
