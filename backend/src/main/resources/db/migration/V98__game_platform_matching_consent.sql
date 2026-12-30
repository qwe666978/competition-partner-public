CREATE TABLE user_game_platform_matching_consents (
    user_id BIGINT PRIMARY KEY,
    version BIGINT NOT NULL,
    use_for_matching BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at DATETIME(6) NOT NULL,
    FOREIGN KEY (user_id) REFERENCES users(id),
    CHECK (version >= 1),
    CHECK (use_for_matching IN (0, 1))
) ENGINE=InnoDB;
-- Separate self-preview use permission only. No backfill, display grant or preference changes.
