CREATE TABLE user_game_preferences (
 user_id BIGINT NOT NULL PRIMARY KEY,
 version BIGINT NOT NULL,
 mode VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 updated_at DATETIME(6) NOT NULL,
 FOREIGN KEY(user_id) REFERENCES users(id),
 CHECK(version>=1), CHECK(mode IN ('UNKNOWN','NONE','SELECTED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE user_game_choices (
 user_id BIGINT NOT NULL, game_id BIGINT NOT NULL,
 PRIMARY KEY(user_id,game_id), FOREIGN KEY(user_id) REFERENCES user_game_preferences(user_id),
 FOREIGN KEY(game_id) REFERENCES matching_games(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- No seed, no public projection or matching authorization.
