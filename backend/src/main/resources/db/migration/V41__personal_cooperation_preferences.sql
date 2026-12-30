CREATE TABLE user_cooperation_preferences (
 user_id BIGINT NOT NULL PRIMARY KEY,
 version BIGINT NOT NULL,
 mode VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 use_for_matching BOOLEAN NOT NULL DEFAULT FALSE,
 display_summary BOOLEAN NOT NULL DEFAULT FALSE,
 updated_at DATETIME(6) NOT NULL,
 FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE,
 CHECK(version>=1),
 CHECK(mode IN ('UNKNOWN','ONLINE_ONLY','OFFLINE_ONLY','BOTH_ACCEPTED')),
 CHECK(use_for_matching IN (0,1) AND display_summary IN (0,1)),
 CHECK(NOT display_summary OR use_for_matching)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE user_cooperation_preference_events (
 user_id BIGINT NOT NULL,
 version BIGINT NOT NULL,
 mode_changed BOOLEAN NOT NULL,
 use_for_matching BOOLEAN NOT NULL,
 display_summary BOOLEAN NOT NULL,
 created_at DATETIME(6) NOT NULL,
 PRIMARY KEY(user_id,version),
 FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE,
 CHECK(version>=1),
 CHECK(mode_changed IN (0,1) AND use_for_matching IN (0,1) AND display_summary IN (0,1)),
 CHECK(NOT display_summary OR use_for_matching)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- No backfill. Missing row: version 0, UNKNOWN, both grants false. GET never creates data.
-- Legacy cooperation_mode and existing matching-consent permissions are intentionally untouched.
