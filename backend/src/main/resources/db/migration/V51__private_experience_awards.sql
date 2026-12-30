CREATE TABLE experience_revision_awards (
 experience_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 revision_no BIGINT NOT NULL,
 award_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 owner_id BIGINT NOT NULL,
 name VARCHAR(100) NOT NULL,
 level_text VARCHAR(100) NOT NULL,
 awarded_on DATE NULL,
 source_type VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'USER_CLAIM',
 created_at DATETIME(6) NOT NULL,
 PRIMARY KEY(experience_id,revision_no,award_id),
 FOREIGN KEY(experience_id,revision_no) REFERENCES experience_revisions(experience_id,revision_no) ON DELETE CASCADE,
 FOREIGN KEY(experience_id,owner_id) REFERENCES experiences(id,owner_id) ON DELETE CASCADE,
 CONSTRAINT ck_award_name CHECK(CHAR_LENGTH(TRIM(name))>0),
 CONSTRAINT ck_award_source CHECK(source_type='USER_CLAIM')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
