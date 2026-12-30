CREATE TABLE experience_revision_event_links (
 experience_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 revision_no BIGINT NOT NULL,
 owner_id BIGINT NOT NULL,
 scope_id BIGINT NOT NULL,
 competition_revision_id BIGINT NOT NULL,
 competition_title VARCHAR(160) NOT NULL,
 category_code VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 edition_name VARCHAR(100) NOT NULL,
 scope_name VARCHAR(100) NULL,
 linked_at DATETIME(6) NOT NULL,
 reference_type VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'USER_EVENT_REFERENCE',
 PRIMARY KEY(experience_id,revision_no),
 FOREIGN KEY(experience_id,revision_no) REFERENCES experience_revisions(experience_id,revision_no) ON DELETE CASCADE,
 FOREIGN KEY(experience_id,owner_id) REFERENCES experiences(id,owner_id) ON DELETE CASCADE,
 FOREIGN KEY(competition_revision_id,scope_id) REFERENCES competition_revisions(id,scope_id),
 FOREIGN KEY(category_code) REFERENCES categories(code),
 CHECK(reference_type='USER_EVENT_REFERENCE')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
