CREATE TABLE competition_leads (
    id BIGINT NOT NULL AUTO_INCREMENT,
    submitter_id BIGINT NOT NULL,
    source_url VARCHAR(2048) NOT NULL,
    source_host VARCHAR(253) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    note VARCHAR(1000) NOT NULL,
    status VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'SUBMITTED',
    version BIGINT NOT NULL DEFAULT 1,
    assignee_id BIGINT NULL,
    resolved_scope_id BIGINT NULL,
    resolution_note VARCHAR(1000) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    claimed_at DATETIME(6) NULL,
    resolved_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    KEY ix_lead_owner (submitter_id,id),
    KEY ix_lead_queue (status,assignee_id,id),
    KEY ix_lead_assignee (assignee_id,id),
    CONSTRAINT fk_lead_submitter FOREIGN KEY (submitter_id) REFERENCES users(id),
    CONSTRAINT fk_lead_assignee FOREIGN KEY (assignee_id) REFERENCES users(id),
    CONSTRAINT fk_lead_scope FOREIGN KEY (resolved_scope_id) REFERENCES competition_scopes(id),
    CONSTRAINT ck_lead_version CHECK (version>=1),
    CONSTRAINT ck_lead_distinct_reviewer CHECK (assignee_id IS NULL OR assignee_id<>submitter_id),
    CONSTRAINT ck_lead_state CHECK (
      (status='SUBMITTED' AND assignee_id IS NULL AND claimed_at IS NULL AND resolved_at IS NULL AND resolution_note IS NULL AND resolved_scope_id IS NULL)
      OR (status='IN_REVIEW' AND assignee_id IS NOT NULL AND claimed_at IS NOT NULL AND resolved_at IS NULL AND resolution_note IS NULL AND resolved_scope_id IS NULL)
      OR (status='RESOLVED' AND assignee_id IS NOT NULL AND claimed_at IS NOT NULL AND resolved_at IS NOT NULL AND resolution_note IS NOT NULL AND resolved_scope_id IS NOT NULL)
      OR (status='REJECTED' AND assignee_id IS NOT NULL AND claimed_at IS NOT NULL AND resolved_at IS NOT NULL AND resolution_note IS NOT NULL AND resolved_scope_id IS NULL)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE competition_lead_events (
    id BIGINT NOT NULL AUTO_INCREMENT,
    lead_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    action VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    version BIGINT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uq_lead_event_version (lead_id,version),
    CONSTRAINT fk_lead_event FOREIGN KEY (lead_id) REFERENCES competition_leads(id),
    CONSTRAINT fk_lead_event_actor FOREIGN KEY (actor_id) REFERENCES users(id),
    CONSTRAINT ck_lead_event_action CHECK (action IN ('SUBMITTED','CLAIMED','RESOLVED','REJECTED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE notifications
    MODIFY COLUMN scope_id BIGINT NULL,
    MODIFY COLUMN revision_id BIGINT NULL,
    ADD COLUMN lead_id BIGINT NULL,
    ADD CONSTRAINT fk_notification_lead FOREIGN KEY (lead_id) REFERENCES competition_leads(id),
    ADD CONSTRAINT ck_notification_context CHECK (
      (lead_id IS NULL AND scope_id IS NOT NULL AND revision_id IS NOT NULL)
      OR (lead_id IS NOT NULL AND scope_id IS NULL AND revision_id IS NULL)
    );
