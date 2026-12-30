CREATE TABLE experience_matching_settings (
 user_id BIGINT PRIMARY KEY,
 version BIGINT NOT NULL,
 use_for_matching BOOLEAN NOT NULL,
 display_summary BOOLEAN NOT NULL,
 updated_at DATETIME(6) NOT NULL,
 FOREIGN KEY(user_id) REFERENCES users(id),
 CHECK(version BETWEEN 1 AND 9007199254740991),
 CHECK(use_for_matching IN (0,1) AND display_summary IN (0,1)),
 CHECK(NOT display_summary OR use_for_matching)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE experience_matching_zero_domains (
 user_id BIGINT NOT NULL,
 category_code VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 PRIMARY KEY(user_id,category_code),
 FOREIGN KEY(user_id) REFERENCES experience_matching_settings(user_id),
 CHECK(category_code IN ('ACADEMIC','TECHNOLOGY','ENTREPRENEURSHIP','ARTS','SPORTS','ESPORTS','OTHER'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE experience_matching_events (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 user_id BIGINT NOT NULL,
 version BIGINT NOT NULL,
 event_kind VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 invalidated_domain VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NULL,
 use_for_matching BOOLEAN NOT NULL,
 display_summary BOOLEAN NOT NULL,
 zero_domains_json JSON NOT NULL,
 recorded_at DATETIME(6) NOT NULL,
 UNIQUE KEY uq_experience_matching_event(user_id,version),
 FOREIGN KEY(user_id) REFERENCES experience_matching_settings(user_id),
 CHECK(event_kind IN ('SETTINGS_SAVED','ZERO_INVALIDATED')),
 CHECK(version BETWEEN 1 AND 9007199254740991),
 CHECK(use_for_matching IN (0,1) AND display_summary IN (0,1)),
 CHECK(NOT display_summary OR use_for_matching),
 CHECK(JSON_TYPE(zero_domains_json)='ARRAY'),
 CHECK((event_kind='SETTINGS_SAVED' AND invalidated_domain IS NULL) OR
       (event_kind='ZERO_INVALIDATED' AND invalidated_domain IS NOT NULL AND
        invalidated_domain IN ('ACADEMIC','TECHNOLOGY','ENTREPRENEURSHIP','ARTS','SPORTS','ESPORTS','OTHER')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE experience_matching_requests (
 user_id BIGINT NOT NULL,
 request_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 response_json JSON NOT NULL,
 recorded_at DATETIME(6) NOT NULL,
 PRIMARY KEY(user_id,request_key),
 FOREIGN KEY(user_id) REFERENCES experience_matching_settings(user_id),
 CHECK(CHAR_LENGTH(request_key) BETWEEN 16 AND 100)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
