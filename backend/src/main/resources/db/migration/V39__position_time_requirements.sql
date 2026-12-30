-- Matching requirements only: never infer existing intent or change team admission rules.
CREATE TABLE team_position_time_drafts (
    position_id BIGINT NOT NULL PRIMARY KEY,
    sync_mode VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    weekly_hours DECIMAL(5,2) NULL,
    hard_minimum BOOLEAN NOT NULL,
    FOREIGN KEY (position_id) REFERENCES team_positions(id) ON DELETE CASCADE,
    CHECK (hard_minimum IN (0,1)),
    CHECK (
      (sync_mode='REQUIRED'
       AND (weekly_hours IS NULL OR (weekly_hours BETWEEN 0.25 AND 168.00 AND MOD(weekly_hours*100,25)=0))
       AND (hard_minimum=FALSE OR weekly_hours IS NOT NULL))
      OR (sync_mode='NOT_REQUIRED' AND weekly_hours IS NULL AND hard_minimum=FALSE)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE team_submission_position_time_rules (
    submission_id BIGINT NOT NULL,
    position_id BIGINT NOT NULL,
    sync_mode VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    weekly_hours DECIMAL(5,2) NULL,
    hard_minimum BOOLEAN NOT NULL,
    PRIMARY KEY (submission_id,position_id),
    FOREIGN KEY (submission_id,position_id) REFERENCES team_submission_positions(submission_id,position_id) ON DELETE CASCADE,
    CHECK (hard_minimum IN (0,1)),
    CHECK (
      (sync_mode='REQUIRED'
       AND (weekly_hours IS NULL OR (weekly_hours BETWEEN 0.25 AND 168.00 AND MOD(weekly_hours*100,25)=0))
       AND (hard_minimum=FALSE OR weekly_hours IS NOT NULL))
      OR (sync_mode='NOT_REQUIRED' AND weekly_hours IS NULL AND hard_minimum=FALSE)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- No row means UNKNOWN, weeklyHours=null, hardMinimum=false. No backfill.
