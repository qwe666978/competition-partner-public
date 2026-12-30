CREATE TABLE competition_archive_appeals (
    id BIGINT NOT NULL AUTO_INCREMENT,
    scope_id BIGINT NOT NULL,
    archive_version BIGINT NOT NULL,
    applicant_id BIGINT NOT NULL,
    reason VARCHAR(2000) NOT NULL,
    state VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING',
    pending_slot TINYINT GENERATED ALWAYS AS (CASE WHEN state='PENDING' THEN 1 ELSE NULL END) STORED,
    decision_reason VARCHAR(2000) NULL,
    decided_by BIGINT NULL,
    decided_at TIMESTAMP(6) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY(id),
    UNIQUE KEY uq_archive_appeal_pending(scope_id,archive_version,pending_slot),
    KEY ix_archive_appeal_owner(applicant_id,scope_id,id),
    CONSTRAINT fk_archive_appeal_event FOREIGN KEY(scope_id,archive_version) REFERENCES competition_publication_events(scope_id,version),
    CONSTRAINT fk_archive_appeal_applicant FOREIGN KEY(applicant_id) REFERENCES users(id),
    CONSTRAINT fk_archive_appeal_decider FOREIGN KEY(decided_by) REFERENCES users(id),
    CONSTRAINT ck_archive_appeal_reason CHECK(CHAR_LENGTH(TRIM(reason))>0),
    CONSTRAINT ck_archive_appeal_state CHECK (
      (state='PENDING' AND decision_reason IS NULL AND decided_by IS NULL AND decided_at IS NULL)
      OR (state IN ('SUPPORTED','REJECTED') AND decision_reason IS NOT NULL AND CHAR_LENGTH(TRIM(decision_reason))>0 AND decided_by IS NOT NULL AND decided_at IS NOT NULL AND decided_by<>applicant_id)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
