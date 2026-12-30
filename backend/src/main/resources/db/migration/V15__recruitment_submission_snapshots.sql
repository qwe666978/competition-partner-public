ALTER TABLE team_positions ADD retired_at DATETIME(6) NULL;
CREATE TABLE team_recruitment_submissions (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, team_id BIGINT NOT NULL, scope_id BIGINT NOT NULL,
 competition_revision_id BIGINT NOT NULL, submitted_version BIGINT NOT NULL,
 state VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING',
 pending_slot TINYINT GENERATED ALWAYS AS (CASE WHEN state='PENDING' THEN 1 ELSE NULL END) STORED,
 name VARCHAR(100) NOT NULL, goal VARCHAR(1000) NOT NULL, capacity INT NOT NULL,
 recruitment_deadline DATETIME(6) NOT NULL, cooperation_mode VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 city_text VARCHAR(100) NULL, captain_position_code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 created_at DATETIME(6) NOT NULL, closed_at DATETIME(6) NULL, closed_by BIGINT NULL, close_reason VARCHAR(800) NULL,
 UNIQUE KEY uq_recruitment_pending(team_id,pending_slot), UNIQUE KEY uq_recruitment_version(team_id,submitted_version),
 UNIQUE KEY uq_recruitment_context(id,team_id), KEY ix_recruitment_owner(team_id,id),
 FOREIGN KEY(team_id,scope_id) REFERENCES teams(id,scope_id),
 FOREIGN KEY(competition_revision_id,scope_id) REFERENCES competition_revisions(id,scope_id), FOREIGN KEY(closed_by) REFERENCES users(id),
 CHECK(submitted_version>=2 AND capacity BETWEEN 1 AND 100),
 CHECK(CHAR_LENGTH(TRIM(name))>0 AND CHAR_LENGTH(TRIM(goal))>0),
 CHECK(cooperation_mode IN ('ONLINE','OFFLINE','HYBRID')),
 CHECK(cooperation_mode='ONLINE' OR (city_text IS NOT NULL AND CHAR_LENGTH(TRIM(city_text))>0)),
 CHECK((state='PENDING' AND closed_at IS NULL AND closed_by IS NULL AND close_reason IS NULL)
    OR (state IN ('WITHDRAWN','CANCELLED') AND closed_at>=created_at AND closed_by IS NOT NULL AND close_reason IS NOT NULL AND CHAR_LENGTH(TRIM(close_reason))>0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE team_submission_positions (
 submission_id BIGINT NOT NULL, team_id BIGINT NOT NULL, position_id BIGINT NOT NULL,
 code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL, title VARCHAR(100) NOT NULL,
 target_count INT NOT NULL, requirements_text VARCHAR(1000) NULL,
 PRIMARY KEY(submission_id,position_id), UNIQUE KEY uq_submission_code(submission_id,code),
 FOREIGN KEY(submission_id,team_id) REFERENCES team_recruitment_submissions(id,team_id),
 FOREIGN KEY(position_id,team_id) REFERENCES team_positions(id,team_id),
 CHECK(target_count BETWEEN 1 AND 100 AND CHAR_LENGTH(TRIM(title))>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE team_submission_skills (
 submission_id BIGINT NOT NULL, position_id BIGINT NOT NULL, skill_id BIGINT NOT NULL,
 skill_name VARCHAR(60) NOT NULL, skill_domain VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 required_level INT NOT NULL, importance INT NOT NULL, hard_required BOOLEAN NOT NULL,
 PRIMARY KEY(submission_id,position_id,skill_id), FOREIGN KEY(submission_id,position_id) REFERENCES team_submission_positions(submission_id,position_id),
 FOREIGN KEY(skill_id) REFERENCES skills(id), CHECK(required_level BETWEEN 1 AND 5 AND importance BETWEEN 1 AND 10)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
