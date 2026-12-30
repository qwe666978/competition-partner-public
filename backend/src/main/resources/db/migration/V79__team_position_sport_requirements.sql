CREATE TABLE team_position_sport_rules (
    position_id BIGINT NOT NULL PRIMARY KEY,
    team_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    mode VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    hard_required BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE KEY uq_position_sport_context (position_id,sport_id),
    KEY ix_position_sport_team (team_id),
    FOREIGN KEY (position_id,team_id) REFERENCES team_positions(id,team_id) ON DELETE CASCADE,
    FOREIGN KEY (sport_id) REFERENCES matching_sports(id),
    CHECK (mode IN ('ANY','SELECTED')),
    CHECK (hard_required IN (0,1) AND (mode='SELECTED' OR hard_required=FALSE))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE team_position_sport_choices (
    position_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    sport_position_id BIGINT NOT NULL,
    slot TINYINT NOT NULL,
    PRIMARY KEY (position_id,sport_position_id),
    UNIQUE KEY uq_position_sport_slot (position_id,slot),
    FOREIGN KEY (position_id,sport_id) REFERENCES team_position_sport_rules(position_id,sport_id) ON DELETE CASCADE,
    FOREIGN KEY (sport_position_id,sport_id) REFERENCES matching_sport_positions(id,sport_id),
    CHECK (slot BETWEEN 1 AND 5)
) ENGINE=InnoDB;
ALTER TABLE team_submission_sports ADD UNIQUE KEY uq_submission_sport_context (submission_id,sport_id);
CREATE TABLE team_submission_position_sport_rules (
    submission_id BIGINT NOT NULL,
    position_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    mode VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    hard_required BOOLEAN NOT NULL,
    PRIMARY KEY (submission_id,position_id),
    UNIQUE KEY uq_submission_position_sport (submission_id,position_id,sport_id),
    FOREIGN KEY (submission_id,position_id) REFERENCES team_submission_positions(submission_id,position_id) ON DELETE CASCADE,
    FOREIGN KEY (submission_id,sport_id) REFERENCES team_submission_sports(submission_id,sport_id) ON DELETE CASCADE,
    CHECK (mode IN ('ANY','SELECTED')),
    CHECK (hard_required IN (0,1) AND (mode='SELECTED' OR hard_required=FALSE))
) ENGINE=InnoDB;
CREATE TABLE team_submission_position_sport_choices (
    submission_id BIGINT NOT NULL,
    position_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    sport_position_id BIGINT NOT NULL,
    slot TINYINT NOT NULL,
    code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(60) NOT NULL,
    PRIMARY KEY (submission_id,position_id,sport_position_id),
    UNIQUE KEY uq_submission_position_sport_slot (submission_id,position_id,slot),
    FOREIGN KEY (submission_id,position_id,sport_id) REFERENCES team_submission_position_sport_rules(submission_id,position_id,sport_id) ON DELETE CASCADE,
    FOREIGN KEY (sport_position_id,sport_id) REFERENCES matching_sport_positions(id,sport_id),
    CHECK (slot BETWEEN 1 AND 5 AND CHAR_LENGTH(TRIM(code))>0 AND CHAR_LENGTH(TRIM(name))>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- UNKNOWN is absent. No seeds, personal preference reads, matching execution or membership changes.
