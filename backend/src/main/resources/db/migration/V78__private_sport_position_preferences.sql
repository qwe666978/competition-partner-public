CREATE TABLE user_sport_position_preferences (
    user_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    version BIGINT NOT NULL,
    mode VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (user_id, sport_id),
    FOREIGN KEY (user_id) REFERENCES users(id),
    FOREIGN KEY (sport_id) REFERENCES matching_sports(id),
    CHECK (version >= 1),
    CHECK (mode IN ('UNKNOWN', 'ANY', 'SELECTED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE user_sport_position_choices (
    user_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    position_id BIGINT NOT NULL,
    PRIMARY KEY (user_id, sport_id, position_id),
    FOREIGN KEY (user_id, sport_id) REFERENCES user_sport_position_preferences(user_id, sport_id),
    FOREIGN KEY (position_id, sport_id) REFERENCES matching_sport_positions(id, sport_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- Private preferences only; no seed, grants, matching input or recruitment changes.
