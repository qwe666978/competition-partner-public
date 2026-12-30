-- UNKNOWN is sparse. No inference from old free text or historical submissions.
CREATE TABLE team_position_location_drafts (
 position_id BIGINT NOT NULL PRIMARY KEY,
 mode VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 FOREIGN KEY(position_id) REFERENCES team_positions(id) ON DELETE CASCADE,
 CHECK(mode IN ('ANY_CITY','SELECTED_CITIES'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE team_position_location_cities (
 position_id BIGINT NOT NULL,
 city_id BIGINT NOT NULL,
 slot TINYINT NOT NULL,
 PRIMARY KEY(position_id,city_id), UNIQUE KEY uq_position_location_slot(position_id,slot),
 FOREIGN KEY(position_id) REFERENCES team_position_location_drafts(position_id) ON DELETE CASCADE,
 FOREIGN KEY(city_id) REFERENCES matching_cities(id), CHECK(slot BETWEEN 1 AND 5)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE team_submission_position_location_rules (
 submission_id BIGINT NOT NULL,
 position_id BIGINT NOT NULL,
 mode VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 PRIMARY KEY(submission_id,position_id),
 FOREIGN KEY(submission_id,position_id) REFERENCES team_submission_positions(submission_id,position_id) ON DELETE CASCADE,
 CHECK(mode IN ('ANY_CITY','SELECTED_CITIES'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE team_submission_position_location_cities (
 submission_id BIGINT NOT NULL,
 position_id BIGINT NOT NULL,
 city_id BIGINT NOT NULL,
 slot TINYINT NOT NULL,
 region_name VARCHAR(60) NOT NULL,
 city_name VARCHAR(60) NOT NULL,
 PRIMARY KEY(submission_id,position_id,city_id),
 UNIQUE KEY uq_submission_location_slot(submission_id,position_id,slot),
 FOREIGN KEY(submission_id,position_id) REFERENCES team_submission_position_location_rules(submission_id,position_id) ON DELETE CASCADE,
 FOREIGN KEY(city_id) REFERENCES matching_cities(id), CHECK(slot BETWEEN 1 AND 5),
 CHECK(CHAR_LENGTH(TRIM(region_name))>0 AND CHAR_LENGTH(TRIM(city_name))>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
