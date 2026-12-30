CREATE TABLE user_sport_venue_preferences (
    user_id BIGINT NOT NULL,
    city_id BIGINT NOT NULL,
    version BIGINT NOT NULL,
    mode VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (user_id, city_id),
    FOREIGN KEY (user_id) REFERENCES users(id),
    FOREIGN KEY (city_id) REFERENCES matching_cities(id),
    CHECK (version >= 1),
    CHECK (mode IN ('UNKNOWN', 'NONE', 'SELECTED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE user_sport_venue_choices (
    user_id BIGINT NOT NULL,
    city_id BIGINT NOT NULL,
    venue_id BIGINT NOT NULL,
    PRIMARY KEY (user_id, city_id, venue_id),
    FOREIGN KEY (user_id, city_id) REFERENCES user_sport_venue_preferences(user_id, city_id),
    FOREIGN KEY (venue_id, city_id) REFERENCES matching_sport_venues(id, city_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- Private preferences only; no seed, grants, matching input or recruitment changes.
