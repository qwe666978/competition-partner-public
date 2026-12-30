CREATE TABLE user_game_region_preferences (
    user_id BIGINT NOT NULL,
    platform_id BIGINT NOT NULL,
    version BIGINT NOT NULL,
    mode VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (user_id, platform_id),
    FOREIGN KEY (user_id) REFERENCES users(id),
    FOREIGN KEY (platform_id) REFERENCES matching_game_platforms(id),
    CHECK (version >= 1),
    CHECK (mode IN ('UNKNOWN', 'NONE', 'SELECTED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE user_game_region_choices (
    user_id BIGINT NOT NULL,
    platform_id BIGINT NOT NULL,
    region_id BIGINT NOT NULL,
    PRIMARY KEY (user_id, platform_id, region_id),
    FOREIGN KEY (user_id, platform_id) REFERENCES user_game_region_preferences(user_id, platform_id),
    FOREIGN KEY (region_id, platform_id) REFERENCES matching_game_regions(id, platform_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- Private preferences only; no seed, grants, matching input or recruitment changes.
