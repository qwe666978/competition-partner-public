ALTER TABLE team_recruitment_submissions
 ADD review_version BIGINT NOT NULL DEFAULT 1,
 ADD claimed_by BIGINT NULL,
 ADD claimed_at DATETIME(6) NULL,
 ADD CONSTRAINT fk_recruitment_reviewer FOREIGN KEY(claimed_by) REFERENCES users(id),
 ADD CONSTRAINT ck_recruitment_assignment CHECK(
   (claimed_by IS NULL AND claimed_at IS NULL AND review_version=1) OR
   (claimed_by IS NOT NULL AND claimed_at IS NOT NULL AND claimed_at>=created_at AND review_version>=2)),
 ADD CONSTRAINT ck_recruitment_no_self_claim CHECK(claimed_by IS NULL OR claimed_by<>submitted_by),
 ADD KEY ix_recruitment_review_queue(state,claimed_by,created_at,id);

CREATE TABLE team_recruitment_review_events (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 submission_id BIGINT NOT NULL,
 actor_id BIGINT NOT NULL,
 action VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 review_version BIGINT NOT NULL,
 created_at DATETIME(6) NOT NULL,
 UNIQUE KEY uq_recruitment_review_event(submission_id,review_version),
 FOREIGN KEY(submission_id) REFERENCES team_recruitment_submissions(id),
 FOREIGN KEY(actor_id) REFERENCES users(id),
 CHECK(action='CLAIMED' AND review_version>=2)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
