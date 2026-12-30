CREATE TABLE experience_publication_settings (
 experience_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
 owner_id BIGINT NOT NULL,version BIGINT NOT NULL,revision_no BIGINT NOT NULL,
 enabled BOOLEAN NOT NULL,field_mask INT NOT NULL,policy_version VARCHAR(32) NOT NULL,recorded_at DATETIME(6) NOT NULL,
 FOREIGN KEY(experience_id,owner_id) REFERENCES experiences(id,owner_id),
 FOREIGN KEY(experience_id,revision_no) REFERENCES experience_revisions(experience_id,revision_no),
 CHECK(version BETWEEN 1 AND 9007199254740991),CHECK(enabled IN (0,1)),CHECK(field_mask BETWEEN 0 AND 31),CHECK(policy_version='RESUME_PUBLICATION_V1')
) ENGINE=InnoDB;
CREATE TABLE experience_publication_commands (
 experience_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 result_version BIGINT NOT NULL,revision_no BIGINT NOT NULL,enabled BOOLEAN NOT NULL,recorded_at DATETIME(6) NOT NULL,
 PRIMARY KEY(experience_id,request_key),
 FOREIGN KEY(experience_id) REFERENCES experience_publication_settings(experience_id),
 FOREIGN KEY(experience_id,revision_no) REFERENCES experience_revisions(experience_id,revision_no),
 CHECK(result_version BETWEEN 1 AND 9007199254740991),CHECK(enabled IN (0,1))
) ENGINE=InnoDB;
