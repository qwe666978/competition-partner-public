ALTER TABLE competition_revisions
    ADD COLUMN submitted_at DATETIME(6) NULL,
    ADD COLUMN review_note VARCHAR(1000) NULL,
    ADD UNIQUE KEY uq_competition_revision_scope (id,scope_id);

ALTER TABLE competition_scopes
    ADD COLUMN current_revision_id BIGINT NULL,
    ADD COLUMN approved_revision_id BIGINT NULL,
    ADD CONSTRAINT fk_scope_current_revision FOREIGN KEY (current_revision_id,id) REFERENCES competition_revisions(id,scope_id),
    ADD CONSTRAINT fk_scope_approved_revision FOREIGN KEY (approved_revision_id,id) REFERENCES competition_revisions(id,scope_id);

UPDATE competition_scopes s JOIN competition_revisions r ON r.scope_id=s.id AND r.revision_no=1
SET s.current_revision_id=r.id;

CREATE TABLE competition_review_tasks (
    revision_id BIGINT NOT NULL,
    scope_id BIGINT NOT NULL,
    assignee_user_id BIGINT NULL,
    state VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING',
    claimed_at DATETIME(6) NULL,
    finished_at DATETIME(6) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (revision_id),
    KEY ix_review_queue (state,assignee_user_id,revision_id),
    CONSTRAINT fk_review_task_revision FOREIGN KEY (revision_id,scope_id) REFERENCES competition_revisions(id,scope_id),
    CONSTRAINT fk_review_task_assignee FOREIGN KEY (assignee_user_id) REFERENCES users(id),
    CONSTRAINT ck_review_task_state CHECK (state IN ('PENDING','DONE','CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE review_events (
    id BIGINT NOT NULL AUTO_INCREMENT,
    scope_id BIGINT NOT NULL,
    revision_id BIGINT NOT NULL,
    actor_user_id BIGINT NOT NULL,
    action VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    note VARCHAR(1000) NULL,
    checks_json JSON NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    KEY ix_review_events_revision (revision_id,id),
    CONSTRAINT fk_review_event_revision FOREIGN KEY (revision_id,scope_id) REFERENCES competition_revisions(id,scope_id),
    CONSTRAINT fk_review_event_actor FOREIGN KEY (actor_user_id) REFERENCES users(id),
    CONSTRAINT ck_review_event_action CHECK (action IN ('SUBMITTED','WITHDRAWN','REVISION_CREATED','CLAIMED','APPROVED','REJECTED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE business_idempotency (
    actor_user_id BIGINT NOT NULL,
    operation VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    target_id BIGINT NOT NULL,
    idempotency_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    response_json JSON NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (actor_user_id,operation,target_id,idempotency_key),
    CONSTRAINT fk_idempotency_actor FOREIGN KEY (actor_user_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE published_competition_keys (
    identity_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    scope_id BIGINT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (identity_hash),
    UNIQUE KEY uq_published_identity_scope (scope_id),
    CONSTRAINT fk_published_identity_scope FOREIGN KEY (scope_id) REFERENCES competition_scopes(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE notifications (
    id BIGINT NOT NULL AUTO_INCREMENT,
    recipient_id BIGINT NOT NULL,
    event_key VARCHAR(120) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    kind VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    scope_id BIGINT NOT NULL,
    revision_id BIGINT NOT NULL,
    title VARCHAR(160) NOT NULL,
    body VARCHAR(1000) NOT NULL,
    target_path VARCHAR(160) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    read_at DATETIME(6) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uq_notification_event (recipient_id,event_key),
    KEY ix_notification_recipient_time (recipient_id,id),
    KEY ix_notification_unread (recipient_id,read_at,id),
    CONSTRAINT fk_notification_recipient FOREIGN KEY (recipient_id) REFERENCES users(id),
    CONSTRAINT fk_notification_revision FOREIGN KEY (revision_id,scope_id) REFERENCES competition_revisions(id,scope_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE local_role_provisioning (
    user_id BIGINT NOT NULL,
    role VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    source VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (user_id),
    CONSTRAINT fk_local_role_user FOREIGN KEY (user_id) REFERENCES users(id),
    CONSTRAINT ck_local_role CHECK (role='MODERATOR' AND source='LOCAL_TEST_SCRIPT')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
