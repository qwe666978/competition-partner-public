CREATE TABLE matching_cities (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 region_name VARCHAR(60) NOT NULL,
 city_name VARCHAR(60) NOT NULL,
 enabled BOOLEAN NOT NULL DEFAULT FALSE,
 version BIGINT NOT NULL,
 created_at DATETIME(6) NOT NULL,
 updated_at DATETIME(6) NOT NULL,
 UNIQUE KEY uq_matching_city_name(region_name,city_name),
 KEY ix_matching_city_enabled_names(enabled,region_name,city_name),
 CHECK(version>=1), CHECK(enabled IN (0,1)),
 CHECK(CHAR_LENGTH(TRIM(region_name))>0 AND CHAR_LENGTH(TRIM(city_name))>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE matching_city_events (
 city_id BIGINT NOT NULL,
 version BIGINT NOT NULL,
 actor_id BIGINT NOT NULL,
 action VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 reason VARCHAR(400) NOT NULL,
 created_at DATETIME(6) NOT NULL,
 PRIMARY KEY(city_id,version),
 FOREIGN KEY(city_id) REFERENCES matching_cities(id),
 FOREIGN KEY(actor_id) REFERENCES users(id),
 CHECK(version>=1), CHECK(action IN ('CREATED','ENABLED','DISABLED')),
 CHECK(CHAR_LENGTH(TRIM(reason))>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- No production seed, no conversion from old free text, no delete/rename API.
