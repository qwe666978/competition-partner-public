CREATE TABLE matching_game_regions (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    platform_id BIGINT NOT NULL,
    code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(60) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    version BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    UNIQUE KEY uq_game_region_code (platform_id, code),
    UNIQUE KEY uq_game_region_parent (id, platform_id),
    KEY ix_game_region_selection (platform_id, enabled, code, name),
    FOREIGN KEY (platform_id) REFERENCES matching_game_platforms(id),
    CHECK (version >= 1),
    CHECK (enabled IN (0, 1)),
    CHECK (CHAR_LENGTH(TRIM(code)) > 0 AND CHAR_LENGTH(TRIM(name)) > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE matching_game_region_events (
    region_id BIGINT NOT NULL,
    platform_id BIGINT NOT NULL,
    version BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    action VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name_snapshot VARCHAR(60) NOT NULL,
    reason VARCHAR(400) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (region_id, version),
    FOREIGN KEY (region_id, platform_id) REFERENCES matching_game_regions(id, platform_id),
    FOREIGN KEY (actor_id) REFERENCES users(id),
    CHECK (version >= 1),
    CHECK (action IN ('CREATED', 'RENAMED', 'ENABLED', 'DISABLED')),
    CHECK (CHAR_LENGTH(TRIM(name_snapshot)) > 0 AND CHAR_LENGTH(TRIM(reason)) > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- No seeds or cross-platform equivalence. Game is derived from the fixed platform parent.
