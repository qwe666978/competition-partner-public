CREATE TABLE user_sport_level_preferences (
    user_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    version BIGINT NOT NULL,
    mode VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    scale_id BIGINT NULL,
    level_index INT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (user_id, sport_id),
    FOREIGN KEY (user_id) REFERENCES users(id),
    FOREIGN KEY (sport_id) REFERENCES matching_sports(id),
    FOREIGN KEY (scale_id, sport_id) REFERENCES matching_sport_level_scales(id, sport_id),
    FOREIGN KEY (scale_id, level_index) REFERENCES matching_sport_scale_levels(scale_id, level_index),
    CHECK (version >= 1),
    CHECK (mode IN ('UNKNOWN', 'SELECTED')),
    CHECK ((mode = 'UNKNOWN' AND scale_id IS NULL AND level_index IS NULL)
        OR (mode = 'SELECTED' AND scale_id IS NOT NULL AND level_index IS NOT NULL)),
    CHECK (level_index IS NULL OR level_index BETWEEN 0 AND 19)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- Self-reported private data. No seeds, grants, matching consent, conversion or score.
