-- No backfill: a team schedule is an explicit captain declaration, not its members' availability.
CREATE TABLE team_schedule_drafts (
    team_id BIGINT NOT NULL PRIMARY KEY,
    time_zone VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    FOREIGN KEY (team_id) REFERENCES teams(id) ON DELETE CASCADE,
    CHECK (CHAR_LENGTH(time_zone) BETWEEN 1 AND 64)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE team_schedule_draft_slots (
    team_id BIGINT NOT NULL,
    slot_number TINYINT NOT NULL,
    weekday TINYINT NOT NULL,
    start_minute SMALLINT NOT NULL,
    end_minute SMALLINT NOT NULL,
    valid_from DATE NULL,
    valid_to DATE NULL,
    PRIMARY KEY (team_id, slot_number),
    FOREIGN KEY (team_id) REFERENCES team_schedule_drafts(team_id) ON DELETE CASCADE,
    CHECK (slot_number BETWEEN 0 AND 27),
    CHECK (weekday BETWEEN 1 AND 7),
    CHECK (start_minute >= 0 AND start_minute < end_minute AND end_minute <= 1440),
    CHECK (valid_from IS NULL OR valid_from >= '1000-01-01'),
    CHECK (valid_to IS NULL OR valid_to >= '1000-01-01'),
    CHECK (valid_from IS NULL OR valid_to IS NULL OR valid_from <= valid_to)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE team_submission_schedules (
    submission_id BIGINT NOT NULL PRIMARY KEY,
    team_id BIGINT NOT NULL,
    time_zone VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    FOREIGN KEY (submission_id, team_id) REFERENCES team_recruitment_submissions(id, team_id) ON DELETE CASCADE,
    CHECK (CHAR_LENGTH(time_zone) BETWEEN 1 AND 64)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE team_submission_schedule_slots (
    submission_id BIGINT NOT NULL,
    slot_number TINYINT NOT NULL,
    weekday TINYINT NOT NULL,
    start_minute SMALLINT NOT NULL,
    end_minute SMALLINT NOT NULL,
    valid_from DATE NULL,
    valid_to DATE NULL,
    PRIMARY KEY (submission_id, slot_number),
    FOREIGN KEY (submission_id) REFERENCES team_submission_schedules(submission_id) ON DELETE CASCADE,
    CHECK (slot_number BETWEEN 0 AND 27),
    CHECK (weekday BETWEEN 1 AND 7),
    CHECK (start_minute >= 0 AND start_minute < end_minute AND end_minute <= 1440),
    CHECK (valid_from IS NULL OR valid_from >= '1000-01-01'),
    CHECK (valid_to IS NULL OR valid_to >= '1000-01-01'),
    CHECK (valid_from IS NULL OR valid_to IS NULL OR valid_from <= valid_to)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
