CREATE TABLE team_position_sport_level_rules (
    position_id BIGINT NOT NULL PRIMARY KEY,
    team_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    mode VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    hard_required BOOLEAN NOT NULL DEFAULT FALSE,
    scale_id BIGINT NULL,
    minimum_index INT NULL,
    maximum_index INT NULL,
    target_index INT NULL,
    KEY ix_position_level_team (team_id),
    FOREIGN KEY (position_id,team_id) REFERENCES team_positions(id,team_id) ON DELETE CASCADE,
    FOREIGN KEY (sport_id) REFERENCES matching_sports(id),
    FOREIGN KEY (scale_id,sport_id) REFERENCES matching_sport_level_scales(id,sport_id),
    FOREIGN KEY (scale_id,minimum_index) REFERENCES matching_sport_scale_levels(scale_id,level_index),
    FOREIGN KEY (scale_id,maximum_index) REFERENCES matching_sport_scale_levels(scale_id,level_index),
    FOREIGN KEY (scale_id,target_index) REFERENCES matching_sport_scale_levels(scale_id,level_index),
    CHECK (mode IN ('ANY','RANGE')),
    CHECK (hard_required IN (0,1)),
    CHECK ((mode='ANY' AND hard_required=FALSE AND scale_id IS NULL AND minimum_index IS NULL AND maximum_index IS NULL AND target_index IS NULL)
        OR (mode='RANGE' AND scale_id IS NOT NULL AND minimum_index IS NOT NULL AND maximum_index IS NOT NULL
            AND minimum_index>=0 AND maximum_index<=19 AND minimum_index<=maximum_index
            AND (target_index IS NULL OR target_index BETWEEN minimum_index AND maximum_index)))
) ENGINE=InnoDB;

CREATE TABLE team_submission_position_sport_levels (
    submission_id BIGINT NOT NULL,
    position_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    mode VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    hard_required BOOLEAN NOT NULL,
    scale_id BIGINT NULL,
    scale_code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NULL,
    scale_name VARCHAR(60) NULL,
    minimum_index INT NULL,
    minimum_code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NULL,
    minimum_name VARCHAR(60) NULL,
    maximum_index INT NULL,
    maximum_code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NULL,
    maximum_name VARCHAR(60) NULL,
    target_index INT NULL,
    target_code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NULL,
    target_name VARCHAR(60) NULL,
    PRIMARY KEY (submission_id,position_id),
    FOREIGN KEY (submission_id,position_id) REFERENCES team_submission_positions(submission_id,position_id) ON DELETE CASCADE,
    FOREIGN KEY (submission_id,sport_id) REFERENCES team_submission_sports(submission_id,sport_id) ON DELETE CASCADE,
    FOREIGN KEY (scale_id,sport_id) REFERENCES matching_sport_level_scales(id,sport_id),
    FOREIGN KEY (scale_id,minimum_index) REFERENCES matching_sport_scale_levels(scale_id,level_index),
    FOREIGN KEY (scale_id,maximum_index) REFERENCES matching_sport_scale_levels(scale_id,level_index),
    FOREIGN KEY (scale_id,target_index) REFERENCES matching_sport_scale_levels(scale_id,level_index),
    CHECK (mode IN ('ANY','RANGE') AND hard_required IN (0,1)),
    CHECK ((mode='ANY' AND hard_required=FALSE AND scale_id IS NULL AND minimum_index IS NULL AND maximum_index IS NULL AND target_index IS NULL)
        OR (mode='RANGE' AND scale_id IS NOT NULL AND minimum_index IS NOT NULL AND maximum_index IS NOT NULL
            AND minimum_index>=0 AND maximum_index<=19 AND minimum_index<=maximum_index
            AND scale_code IS NOT NULL AND scale_name IS NOT NULL AND minimum_code IS NOT NULL AND minimum_name IS NOT NULL AND maximum_code IS NOT NULL AND maximum_name IS NOT NULL
            AND (target_index IS NULL OR (target_index BETWEEN minimum_index AND maximum_index AND target_code IS NOT NULL AND target_name IS NOT NULL))))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- UNKNOWN is absent. No seeds, personal level reads, matching scores or membership changes.
