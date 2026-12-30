ALTER TABLE team_recruitment_submissions
 DROP CHECK team_recruitment_submissions_chk_5,
 ADD CONSTRAINT ck_recruitment_state CHECK(
   (state='PENDING' AND closed_at IS NULL AND closed_by IS NULL AND close_reason IS NULL) OR
   (state IN ('WITHDRAWN','CANCELLED','REJECTED') AND closed_at IS NOT NULL AND closed_at>=created_at
      AND closed_by IS NOT NULL AND close_reason IS NOT NULL AND CHAR_LENGTH(TRIM(close_reason))>0)),
 ADD CONSTRAINT ck_recruitment_rejected CHECK(state<>'REJECTED' OR
   (claimed_by IS NOT NULL AND closed_by=claimed_by AND review_version>=3 AND closed_at>=claimed_at));

ALTER TABLE team_recruitment_review_events
 ADD reason VARCHAR(800) NULL,
 DROP CHECK team_recruitment_review_events_chk_1,
 ADD CONSTRAINT ck_recruitment_review_event CHECK(review_version>=2 AND
   ((action='CLAIMED' AND reason IS NULL) OR
    (action='REJECTED' AND review_version>=3 AND reason IS NOT NULL AND CHAR_LENGTH(TRIM(reason))>0)));
