CREATE TABLE user_matching_consents (
 user_id BIGINT NOT NULL PRIMARY KEY,
 version BIGINT NOT NULL,
 use_skills BOOLEAN NOT NULL DEFAULT FALSE,
 use_common_time BOOLEAN NOT NULL DEFAULT FALSE,
 use_goals BOOLEAN NOT NULL DEFAULT FALSE,
 use_preferences BOOLEAN NOT NULL DEFAULT FALSE,
 display_skills BOOLEAN NOT NULL DEFAULT FALSE,
 display_common_time BOOLEAN NOT NULL DEFAULT FALSE,
 display_goals BOOLEAN NOT NULL DEFAULT FALSE,
 display_preferences BOOLEAN NOT NULL DEFAULT FALSE,
 updated_at DATETIME(6) NOT NULL,
 FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE,
 CHECK(version>=1),
 CHECK(use_skills IN (0,1) AND use_common_time IN (0,1) AND use_goals IN (0,1) AND use_preferences IN (0,1)),
 CHECK(display_skills IN (0,1) AND display_common_time IN (0,1) AND display_goals IN (0,1) AND display_preferences IN (0,1)),
 CHECK((NOT display_skills OR use_skills) AND (NOT display_common_time OR use_common_time)
   AND (NOT display_goals OR use_goals) AND (NOT display_preferences OR use_preferences))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE user_matching_consent_events (
 user_id BIGINT NOT NULL,
 version BIGINT NOT NULL,
 selection_json JSON NOT NULL,
 created_at DATETIME(6) NOT NULL,
 PRIMARY KEY(user_id,version),
 FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE,
 CHECK(version>=1),
 CHECK(JSON_TYPE(selection_json)='OBJECT')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- No backfill: a missing row is explicit default-deny/version 0; GET never creates a record.
