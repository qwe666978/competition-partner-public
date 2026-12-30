CREATE TABLE experiences (
 id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
 owner_id BIGINT NOT NULL,
 visibility VARCHAR(8) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PRIVATE',
 version BIGINT NOT NULL DEFAULT 1,
 request_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 created_at DATETIME(6) NOT NULL,
 UNIQUE KEY uq_experience_request(owner_id,request_key),
 KEY ix_experience_owner(owner_id,created_at,id),
 FOREIGN KEY(owner_id) REFERENCES users(id),
 CHECK(visibility='PRIVATE'), CHECK(version=1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE experience_revisions (
 experience_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 revision_no BIGINT NOT NULL,
 title VARCHAR(100) NOT NULL,
 category_code VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 role_text VARCHAR(200) NOT NULL,
 result_text VARCHAR(2000) NOT NULL,
 start_date DATE NULL, end_date DATE NULL,
 source_type VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'USER_CLAIM',
 PRIMARY KEY(experience_id,revision_no),
 FOREIGN KEY(experience_id) REFERENCES experiences(id) ON DELETE CASCADE,
 CHECK(revision_no=1), CHECK(source_type='USER_CLAIM'),
 CHECK(category_code IN ('ACADEMIC','TECHNOLOGY','ENTREPRENEURSHIP','ARTS','SPORTS','ESPORTS','OTHER')),
 CHECK(CHAR_LENGTH(TRIM(title))>0),
 CHECK(start_date IS NULL OR end_date IS NULL OR start_date<=end_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
