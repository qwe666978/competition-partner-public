CREATE TABLE matching_game_platforms (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    game_id BIGINT NOT NULL,
    code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(60) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    version BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    UNIQUE KEY uq_game_platform_code (game_id, code),
    UNIQUE KEY uq_game_platform_parent (id, game_id),
    KEY ix_game_platform_selection (game_id, enabled, code, name),
    FOREIGN KEY (game_id) REFERENCES matching_games(id),
    CHECK (version >= 1),
    CHECK (enabled IN (0, 1)),
    CHECK (CHAR_LENGTH(TRIM(code)) > 0 AND CHAR_LENGTH(TRIM(name)) > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE matching_game_platform_events (
    platform_id BIGINT NOT NULL,
    game_id BIGINT NOT NULL,
    version BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    action VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name_snapshot VARCHAR(60) NOT NULL,
    reason VARCHAR(400) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (platform_id, version),
    FOREIGN KEY (platform_id, game_id) REFERENCES matching_game_platforms(id, game_id),
    FOREIGN KEY (actor_id) REFERENCES users(id),
    CHECK (version >= 1),
    CHECK (action IN ('CREATED', 'RENAMED', 'ENABLED', 'DISABLED')),
    CHECK (CHAR_LENGTH(TRIM(name_snapshot)) > 0 AND CHAR_LENGTH(TRIM(reason)) > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- No seeds, deletion, parent reassignment, user preferences or recruitment requirements.
