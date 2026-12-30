CREATE TABLE matching_sport_level_scales (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    sport_id BIGINT NOT NULL,
    code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(60) NOT NULL,
    level_count INT NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    version BIGINT NOT NULL,
    active_sport_id BIGINT GENERATED ALWAYS AS (CASE WHEN enabled = 1 THEN sport_id ELSE NULL END) STORED,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    UNIQUE KEY uq_sport_scale_code (sport_id, code),
    UNIQUE KEY uq_sport_scale_parent (id, sport_id),
    UNIQUE KEY uq_sport_scale_active (active_sport_id),
    KEY ix_sport_scale_list (sport_id, code, id),
    FOREIGN KEY (sport_id) REFERENCES matching_sports(id),
    CHECK (level_count BETWEEN 2 AND 20),
    CHECK (enabled IN (0, 1)),
    CHECK (version >= 1),
    CHECK (CHAR_LENGTH(TRIM(code)) > 0 AND CHAR_LENGTH(TRIM(name)) > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE matching_sport_scale_levels (
    scale_id BIGINT NOT NULL,
    level_index INT NOT NULL,
    code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(60) NOT NULL,
    PRIMARY KEY (scale_id, level_index),
    UNIQUE KEY uq_sport_scale_level_code (scale_id, code),
    FOREIGN KEY (scale_id) REFERENCES matching_sport_level_scales(id),
    CHECK (level_index BETWEEN 0 AND 19),
    CHECK (CHAR_LENGTH(TRIM(code)) > 0 AND CHAR_LENGTH(TRIM(name)) > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE matching_sport_level_scale_events (
    scale_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    version BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    action VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    reason VARCHAR(400) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (scale_id, version),
    FOREIGN KEY (scale_id, sport_id) REFERENCES matching_sport_level_scales(id, sport_id),
    FOREIGN KEY (actor_id) REFERENCES users(id),
    CHECK (version >= 1),
    CHECK (action IN ('CREATED', 'ENABLED', 'DISABLED')),
    CHECK (CHAR_LENGTH(TRIM(reason)) > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- No seeds, personal levels, matching authorization, scores, conversion or historical rewrites.
