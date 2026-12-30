-- Private omission does not retire a position while the old approved snapshot can still accept members.
ALTER TABLE team_positions ADD draft_enabled BOOLEAN NOT NULL DEFAULT TRUE;
UPDATE team_positions SET draft_enabled=FALSE WHERE retired_at IS NOT NULL;
ALTER TABLE team_positions ADD CONSTRAINT ck_position_retired_draft CHECK(retired_at IS NULL OR draft_enabled=FALSE);

CREATE TABLE team_position_events (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 team_id BIGINT NOT NULL, position_id BIGINT NOT NULL, actor_id BIGINT NOT NULL,
 team_version BIGINT NOT NULL, action VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 submission_id BIGINT NULL, created_at DATETIME(6) NOT NULL,
 UNIQUE KEY uq_position_event(position_id,team_version,action),
 FOREIGN KEY(position_id,team_id) REFERENCES team_positions(id,team_id),
 FOREIGN KEY(submission_id,team_id) REFERENCES team_recruitment_submissions(id,team_id),
 FOREIGN KEY(actor_id) REFERENCES users(id),
 CHECK(team_version>=2),
 CHECK((action IN ('DRAFT_OMITTED','DRAFT_RESTORED') AND submission_id IS NULL)
   OR (action='RETIRED' AND submission_id IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
