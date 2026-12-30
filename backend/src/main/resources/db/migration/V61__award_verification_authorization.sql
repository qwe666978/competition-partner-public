ALTER TABLE evidence_review_requests ADD UNIQUE KEY uq_review_award_scope(id,experience_id,revision_no,award_id);
CREATE TABLE experience_award_verification_settings (
 experience_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
 owner_id BIGINT NOT NULL, version BIGINT NOT NULL, revision_no BIGINT NOT NULL,
 selected_count INT NOT NULL, policy_version VARCHAR(32) NOT NULL, recorded_at DATETIME(6) NOT NULL,
 UNIQUE(experience_id,revision_no),
 FOREIGN KEY(experience_id,owner_id) REFERENCES experiences(id,owner_id),
 FOREIGN KEY(experience_id,revision_no) REFERENCES experience_revisions(experience_id,revision_no),
 CHECK(version BETWEEN 1 AND 9007199254740991),CHECK(selected_count BETWEEN 0 AND 20),CHECK(policy_version='AWARD_VERIFICATION_V1')
) ENGINE=InnoDB;
CREATE TABLE experience_award_verification_items (
 experience_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL, revision_no BIGINT NOT NULL,
 award_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 PRIMARY KEY(experience_id,award_id),
 FOREIGN KEY(experience_id,revision_no) REFERENCES experience_award_verification_settings(experience_id,revision_no),
 FOREIGN KEY(experience_id,revision_no,award_id) REFERENCES experience_revision_awards(experience_id,revision_no,award_id),
 FOREIGN KEY(request_id,experience_id,revision_no,award_id) REFERENCES evidence_review_requests(id,experience_id,revision_no,award_id)
) ENGINE=InnoDB;
CREATE TABLE experience_award_verification_commands (
 experience_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,request_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,result_version BIGINT NOT NULL,revision_no BIGINT NOT NULL,
 selected_count INT NOT NULL,consent_accepted BOOLEAN NOT NULL,policy_version VARCHAR(32) NOT NULL,recorded_at DATETIME(6) NOT NULL,
 PRIMARY KEY(experience_id,request_key),UNIQUE(experience_id,request_key,revision_no),
 FOREIGN KEY(experience_id) REFERENCES experience_award_verification_settings(experience_id),
 FOREIGN KEY(experience_id,revision_no) REFERENCES experience_revisions(experience_id,revision_no),
 CHECK(result_version BETWEEN 1 AND 9007199254740991),CHECK(selected_count BETWEEN 0 AND 20),CHECK(consent_accepted IN (0,1)),
 CHECK(selected_count=0 OR consent_accepted=1),CHECK(policy_version='AWARD_VERIFICATION_V1')
) ENGINE=InnoDB;
CREATE TABLE experience_award_verification_command_items (
 experience_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,request_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 revision_no BIGINT NOT NULL,award_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 PRIMARY KEY(experience_id,request_key,award_id),
 FOREIGN KEY(experience_id,request_key,revision_no) REFERENCES experience_award_verification_commands(experience_id,request_key,revision_no),
 FOREIGN KEY(experience_id,revision_no,award_id) REFERENCES experience_revision_awards(experience_id,revision_no,award_id),
 FOREIGN KEY(request_id,experience_id,revision_no,award_id) REFERENCES evidence_review_requests(id,experience_id,revision_no,award_id)
) ENGINE=InnoDB;
ALTER TABLE public_resume_entries ADD award_verification_settings_version BIGINT NOT NULL DEFAULT 0,ADD CHECK(award_verification_settings_version BETWEEN 0 AND 9007199254740991);
ALTER TABLE public_resume_entry_commands ADD award_verification_settings_version BIGINT NOT NULL DEFAULT 0,ADD CHECK(award_verification_settings_version BETWEEN 0 AND 9007199254740991);
