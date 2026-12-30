ALTER TABLE evidence_review_requests ADD reviewer_id BIGINT NULL, ADD claimed_at DATETIME(6) NULL,
 ADD FOREIGN KEY(reviewer_id) REFERENCES users(id),
 ADD CHECK((reviewer_id IS NULL AND claimed_at IS NULL) OR (reviewer_id IS NOT NULL AND claimed_at IS NOT NULL AND reviewer_id<>owner_id)),
 ADD INDEX(status,reviewer_id,consented_at,id);
CREATE TABLE evidence_reviewer_commands (
 actor_id BIGINT NOT NULL,
 request_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 result_version BIGINT NOT NULL,
 recorded_at DATETIME(6) NOT NULL,
 PRIMARY KEY(actor_id,request_key),
 FOREIGN KEY(actor_id) REFERENCES users(id),
 FOREIGN KEY(request_id) REFERENCES evidence_review_requests(id)
) ENGINE=InnoDB;
CREATE TABLE evidence_review_access_audit (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 actor_id BIGINT NOT NULL,
 action VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 file_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
 recorded_at DATETIME(6) NOT NULL,
 FOREIGN KEY(request_id) REFERENCES evidence_review_requests(id),
 FOREIGN KEY(actor_id) REFERENCES users(id),
 FOREIGN KEY(request_id,file_id) REFERENCES evidence_review_files(request_id,file_id),
 INDEX(request_id,id),
 CHECK(action IN ('CLAIM','DETAIL','DOWNLOAD')),
 CHECK((action='DOWNLOAD' AND file_id IS NOT NULL) OR (action IN ('CLAIM','DETAIL') AND file_id IS NULL))
) ENGINE=InnoDB;
