CREATE TABLE review_appeal_authorizations (
 appeal_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
 policy_version VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 allow_review BOOLEAN NOT NULL, version BIGINT NOT NULL, updated_at DATETIME(6) NOT NULL,
 FOREIGN KEY(appeal_id) REFERENCES review_appeals(id),
 CHECK(policy_version='REVIEW_APPEAL_ACCESS_V1'),
 CHECK(allow_review IN (0,1)), CHECK(version>0 AND version<=9007199254740991)
) ENGINE=InnoDB;
CREATE TABLE review_appeal_assignments (
 appeal_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
 reviewer_id BIGINT NOT NULL, claimed_at DATETIME(6) NOT NULL,
 FOREIGN KEY(appeal_id) REFERENCES review_appeals(id), FOREIGN KEY(reviewer_id) REFERENCES users(id),
 INDEX ix_appeal_assignee(reviewer_id,claimed_at)
) ENGINE=InnoDB;
CREATE TABLE review_appeal_claim_commands (
 actor_id BIGINT NOT NULL, request_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 appeal_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL, claimed_at DATETIME(6) NOT NULL,
 PRIMARY KEY(actor_id,request_key), FOREIGN KEY(actor_id) REFERENCES users(id),
 FOREIGN KEY(appeal_id) REFERENCES review_appeals(id)
) ENGINE=InnoDB;
CREATE TABLE review_appeal_access_audit (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 appeal_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 actor_id BIGINT NOT NULL, action VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 recorded_at DATETIME(6) NOT NULL,
 FOREIGN KEY(appeal_id) REFERENCES review_appeals(id), FOREIGN KEY(actor_id) REFERENCES users(id),
 CHECK(action IN ('GRANT','REVOKE','CLAIM','DETAIL','HEAD')),
 INDEX ix_appeal_access_audit(appeal_id,recorded_at,id)
) ENGINE=InnoDB;
