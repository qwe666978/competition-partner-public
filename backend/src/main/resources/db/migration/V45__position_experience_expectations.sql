CREATE TABLE team_position_experience_drafts (
 position_id BIGINT NOT NULL PRIMARY KEY,
 mode VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 expected_count TINYINT NULL,
 FOREIGN KEY(position_id) REFERENCES team_positions(id) ON DELETE CASCADE,
 CHECK((mode='UNLIMITED' AND expected_count IS NULL) OR (mode='EXPECTED' AND expected_count IS NOT NULL AND expected_count BETWEEN 1 AND 20))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE team_submission_position_experience_rules (
 submission_id BIGINT NOT NULL,position_id BIGINT NOT NULL,
 mode VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 expected_count TINYINT NULL,
 PRIMARY KEY(submission_id,position_id),
 FOREIGN KEY(submission_id,position_id) REFERENCES team_submission_positions(submission_id,position_id) ON DELETE CASCADE,
 CHECK((mode='UNLIMITED' AND expected_count IS NULL) OR (mode='EXPECTED' AND expected_count IS NOT NULL AND expected_count BETWEEN 1 AND 20))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- UNKNOWN has no row. No old text/history conversion or personal resume reads.
