ALTER TABLE competition_archive_appeals
    DROP CHECK ck_archive_appeal_state,
    ADD KEY ix_archive_appeal_review_state(state,id),
    ADD CONSTRAINT ck_archive_appeal_state CHECK (
      (state='PENDING' AND decision_reason IS NULL AND decided_by IS NULL AND decided_at IS NULL)
      OR (state IN ('SUPPORTED','REJECTED','CLOSED_CHANGED') AND decision_reason IS NOT NULL
        AND CHAR_LENGTH(TRIM(decision_reason))>0 AND decided_by IS NOT NULL
        AND decided_at IS NOT NULL AND decided_by<>applicant_id)
    );
