CREATE TABLE matching_sport_venues (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    city_id BIGINT NOT NULL,
    code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(60) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    version BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    UNIQUE KEY uq_sport_venue_code (city_id, code),
    UNIQUE KEY uq_sport_venue_parent (id, city_id),
    KEY ix_sport_venue_selection (city_id, enabled, code, name),
    FOREIGN KEY (city_id) REFERENCES matching_cities(id),
    CHECK (version >= 1),
    CHECK (enabled IN (0, 1)),
    CHECK (CHAR_LENGTH(TRIM(code)) > 0 AND CHAR_LENGTH(TRIM(name)) > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE matching_sport_venue_events (
    venue_id BIGINT NOT NULL,
    city_id BIGINT NOT NULL,
    version BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    action VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name_snapshot VARCHAR(60) NOT NULL,
    reason VARCHAR(400) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (venue_id, version),
    FOREIGN KEY (venue_id, city_id) REFERENCES matching_sport_venues(id, city_id),
    FOREIGN KEY (actor_id) REFERENCES users(id),
    CHECK (version >= 1),
    CHECK (action IN ('CREATED', 'RENAMED', 'ENABLED', 'DISABLED')),
    CHECK (CHAR_LENGTH(TRIM(name_snapshot)) > 0 AND CHAR_LENGTH(TRIM(reason)) > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- No seeds, deletion, parent reassignment, user preferences or recruitment requirements.
