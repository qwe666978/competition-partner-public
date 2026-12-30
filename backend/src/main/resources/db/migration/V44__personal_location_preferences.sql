CREATE TABLE user_location_preferences (
 user_id BIGINT NOT NULL PRIMARY KEY,
 version BIGINT NOT NULL,
 mode VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 use_for_matching BOOLEAN NOT NULL DEFAULT FALSE,
 display_summary BOOLEAN NOT NULL DEFAULT FALSE,
 updated_at DATETIME(6) NOT NULL,
 FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE,
 CHECK(version>=1),
 CHECK(mode IN ('UNKNOWN','ANY_CITY','SELECTED_CITIES')),
 CHECK(use_for_matching IN (0,1) AND display_summary IN (0,1)),
 CHECK(NOT display_summary OR use_for_matching)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE user_location_preference_events (
 user_id BIGINT NOT NULL,
 version BIGINT NOT NULL,
 content_changed BOOLEAN NOT NULL,
 use_for_matching BOOLEAN NOT NULL,
 display_summary BOOLEAN NOT NULL,
 created_at DATETIME(6) NOT NULL,
 PRIMARY KEY(user_id,version),
 FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE,
 CHECK(version>=1),
 CHECK(content_changed IN (0,1) AND use_for_matching IN (0,1) AND display_summary IN (0,1)),
 CHECK(NOT display_summary OR use_for_matching)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- No backfill. Missing row: version 0, UNKNOWN, both grants false. GET never creates data.
-- No legacy city conversion, no change to other grants or existing matching behavior.

CREATE TABLE user_location_cities (
 user_id BIGINT NOT NULL, city_id BIGINT NOT NULL, slot TINYINT NOT NULL,
 PRIMARY KEY(user_id,city_id), UNIQUE KEY uq_user_location_slot(user_id,slot),
 FOREIGN KEY(user_id) REFERENCES user_location_preferences(user_id) ON DELETE CASCADE,
 FOREIGN KEY(city_id) REFERENCES matching_cities(id), CHECK(slot BETWEEN 1 AND 5)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
