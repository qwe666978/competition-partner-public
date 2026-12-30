CREATE TABLE user_sport_position_matching_consents (
 user_id BIGINT PRIMARY KEY, version BIGINT NOT NULL, use_for_matching BOOLEAN NOT NULL DEFAULT FALSE,
 updated_at DATETIME(6) NOT NULL, FOREIGN KEY(user_id) REFERENCES users(id),
 CHECK(version>=1), CHECK(use_for_matching IN (0,1))
) ENGINE=InnoDB;
-- Independent opt-in, no backfill or public display authorization.
