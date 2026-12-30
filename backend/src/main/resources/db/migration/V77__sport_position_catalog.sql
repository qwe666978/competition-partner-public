CREATE TABLE matching_sport_positions (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    sport_id BIGINT NOT NULL,
    code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(60) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    version BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    UNIQUE KEY uq_sport_position_code (sport_id, code),
    UNIQUE KEY uq_sport_position_parent (id, sport_id),
    KEY ix_sport_position_selection (sport_id, enabled, code, name),
    FOREIGN KEY (sport_id) REFERENCES matching_sports(id),
    CHECK (version >= 1),
    CHECK (enabled IN (0, 1)),
    CHECK (CHAR_LENGTH(TRIM(code)) > 0 AND CHAR_LENGTH(TRIM(name)) > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE matching_sport_position_events (
    position_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    version BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    action VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name_snapshot VARCHAR(60) NOT NULL,
    reason VARCHAR(400) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (position_id, version),
    FOREIGN KEY (position_id, sport_id) REFERENCES matching_sport_positions(id, sport_id),
    FOREIGN KEY (actor_id) REFERENCES users(id),
    CHECK (version >= 1),
    CHECK (action IN ('CREATED', 'RENAMED', 'ENABLED', 'DISABLED')),
    CHECK (CHAR_LENGTH(TRIM(name_snapshot)) > 0 AND CHAR_LENGTH(TRIM(reason)) > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- No seeds, deletion, parent reassignment, user preferences or recruitment requirements.
