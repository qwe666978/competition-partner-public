ALTER TABLE team_recruitment_submissions
 DROP CHECK ck_recruitment_state,
 ADD CONSTRAINT ck_recruitment_state CHECK(
  (state='PENDING' AND closed_at IS NULL AND closed_by IS NULL AND close_reason IS NULL) OR
  (state IN ('WITHDRAWN','CANCELLED','REJECTED','APPROVED') AND closed_at IS NOT NULL AND closed_at>=created_at
    AND closed_by IS NOT NULL AND close_reason IS NOT NULL AND CHAR_LENGTH(TRIM(close_reason))>0)),
 ADD CONSTRAINT ck_recruitment_approved CHECK(state<>'APPROVED' OR
  (claimed_by IS NOT NULL AND closed_by=claimed_by AND review_version>=3 AND closed_at>=claimed_at));

ALTER TABLE teams ADD approved_submission_id BIGINT NULL,
 ADD CONSTRAINT fk_team_approved_submission FOREIGN KEY(approved_submission_id,id) REFERENCES team_recruitment_submissions(id,team_id);

ALTER TABLE team_recruitment_review_events
 ADD checks_json JSON NULL,
 DROP CHECK ck_recruitment_review_event,
 ADD CONSTRAINT ck_recruitment_review_event CHECK(review_version>=2 AND
  ((action='CLAIMED' AND reason IS NULL AND checks_json IS NULL) OR
   (action='REJECTED' AND review_version>=3 AND reason IS NOT NULL AND CHAR_LENGTH(TRIM(reason))>0 AND checks_json IS NULL) OR
   (action='APPROVED' AND review_version>=3 AND reason IS NOT NULL AND CHAR_LENGTH(TRIM(reason))>0 AND checks_json IS NOT NULL)));
