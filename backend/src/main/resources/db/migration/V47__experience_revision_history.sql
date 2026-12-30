ALTER TABLE experiences DROP CHECK experiences_chk_2,
 ADD CONSTRAINT ck_experience_version CHECK(version BETWEEN 1 AND 9007199254740991);
ALTER TABLE experience_revisions DROP CHECK experience_revisions_chk_1,
 ADD CONSTRAINT ck_experience_revision CHECK(revision_no BETWEEN 1 AND 9007199254740991),
 ADD recorded_at DATETIME(6) NULL;
UPDATE experience_revisions r JOIN experiences e ON e.id=r.experience_id SET r.recorded_at=e.created_at;
ALTER TABLE experience_revisions MODIFY recorded_at DATETIME(6) NOT NULL;
CREATE TABLE experience_revision_requests (
 experience_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 revision_no BIGINT NOT NULL,
 PRIMARY KEY(experience_id,request_key),
 FOREIGN KEY(experience_id,revision_no) REFERENCES experience_revisions(experience_id,revision_no) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
