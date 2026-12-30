-- Matching declarations only. UNKNOWN has no row; never infer from legacy HYBRID.
CREATE TABLE team_position_cooperation_drafts (
    position_id BIGINT NOT NULL PRIMARY KEY,
    mode VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    FOREIGN KEY (position_id) REFERENCES team_positions(id) ON DELETE CASCADE,
    CHECK (mode IN ('ONLINE_ONLY','OFFLINE_ONLY','BOTH_REQUIRED','EITHER'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE team_submission_position_cooperation_rules (
    submission_id BIGINT NOT NULL,
    position_id BIGINT NOT NULL,
    mode VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (submission_id,position_id),
    FOREIGN KEY (submission_id,position_id) REFERENCES team_submission_positions(submission_id,position_id) ON DELETE CASCADE,
    CHECK (mode IN ('ONLINE_ONLY','OFFLINE_ONLY','BOTH_REQUIRED','EITHER'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- No backfill, no changes to old submissions, recruitment visibility or membership.
