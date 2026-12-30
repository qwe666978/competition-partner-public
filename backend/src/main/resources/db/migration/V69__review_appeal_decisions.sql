ALTER TABLE review_appeal_assignments ADD UNIQUE KEY uq_appeal_assigned_actor(appeal_id,reviewer_id);
CREATE TABLE review_appeal_decisions (
 appeal_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
 actor_id BIGINT NOT NULL, policy_version VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 outcome VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 explanation TEXT NOT NULL, decided_at DATETIME(6) NOT NULL,
 FOREIGN KEY(appeal_id,actor_id) REFERENCES review_appeal_assignments(appeal_id,reviewer_id),
 CHECK(policy_version='REVIEW_APPEAL_DECISION_V1'), CHECK(outcome IN ('KEEP_RULES','HIDE_RECEIVED')),
 CHECK(CHAR_LENGTH(explanation) BETWEEN 1 AND 1000 AND CHAR_LENGTH(TRIM(explanation))>0)
) ENGINE=InnoDB;
CREATE TABLE review_appeal_decision_commands (
 actor_id BIGINT NOT NULL, request_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 appeal_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 PRIMARY KEY(actor_id,request_key), FOREIGN KEY(actor_id) REFERENCES users(id),
 FOREIGN KEY(appeal_id) REFERENCES review_appeal_decisions(appeal_id)
) ENGINE=InnoDB;
CREATE TABLE review_appeal_decision_audit (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 appeal_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 actor_id BIGINT NOT NULL, recorded_at DATETIME(6) NOT NULL,
 FOREIGN KEY(appeal_id) REFERENCES review_appeal_decisions(appeal_id), FOREIGN KEY(actor_id) REFERENCES users(id),
 INDEX ix_appeal_decision_audit(appeal_id,id)
) ENGINE=InnoDB;
