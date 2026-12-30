CREATE TABLE matching_games (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 name VARCHAR(60) NOT NULL,
 enabled BOOLEAN NOT NULL DEFAULT FALSE,
 version BIGINT NOT NULL,
 created_at DATETIME(6) NOT NULL,
 updated_at DATETIME(6) NOT NULL,
 UNIQUE KEY uq_matching_game_code(code),
 KEY ix_matching_game_enabled_names(enabled,code,name),
 CHECK(version>=1), CHECK(enabled IN (0,1)),
 CHECK(CHAR_LENGTH(TRIM(code))>0 AND CHAR_LENGTH(TRIM(name))>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE matching_game_events (
 game_id BIGINT NOT NULL,
 version BIGINT NOT NULL,
 actor_id BIGINT NOT NULL,
 action VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 name_snapshot VARCHAR(60) NOT NULL,
 reason VARCHAR(400) NOT NULL,
 created_at DATETIME(6) NOT NULL,
 PRIMARY KEY(game_id,version),
 FOREIGN KEY(game_id) REFERENCES matching_games(id),
 FOREIGN KEY(actor_id) REFERENCES users(id),
 CHECK(version>=1), CHECK(action IN ('CREATED','ENABLED','DISABLED','RENAMED')),
 CHECK(CHAR_LENGTH(TRIM(reason))>0), CHECK(CHAR_LENGTH(TRIM(name_snapshot))>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- No production seed, no conversion from old free text, no delete API.
