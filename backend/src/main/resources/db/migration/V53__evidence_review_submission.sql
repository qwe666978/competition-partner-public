ALTER TABLE experience_evidence ADD UNIQUE(id,experience_id,revision_no);
CREATE TABLE evidence_review_requests (
 id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
 experience_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 revision_no BIGINT NOT NULL,
 owner_id BIGINT NOT NULL,
 award_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
 status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING',
 version BIGINT NOT NULL DEFAULT 1,
 policy_version VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 consented_at DATETIME(6) NOT NULL,
 withdrawn_at DATETIME(6) NULL,
 pending_target CHAR(36) CHARACTER SET ascii COLLATE ascii_bin GENERATED ALWAYS AS
   (CASE WHEN status='PENDING' THEN COALESCE(award_id,'EXPERIENCE') ELSE NULL END) STORED,
 UNIQUE(experience_id,revision_no,pending_target),
 UNIQUE(id,experience_id,revision_no),
 INDEX(experience_id,revision_no,consented_at,id),
 FOREIGN KEY(experience_id,revision_no) REFERENCES experience_revisions(experience_id,revision_no),
 FOREIGN KEY(experience_id,owner_id) REFERENCES experiences(id,owner_id),
 FOREIGN KEY(experience_id,revision_no,award_id) REFERENCES experience_revision_awards(experience_id,revision_no,award_id),
 CHECK(status IN ('PENDING','WITHDRAWN')),
 CHECK(version BETWEEN 1 AND 9007199254740991),
 CHECK(policy_version='EVIDENCE_REVIEW_V1'),
 CHECK((status='PENDING' AND withdrawn_at IS NULL) OR (status='WITHDRAWN' AND withdrawn_at IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE evidence_review_files (
 request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 experience_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 revision_no BIGINT NOT NULL,
 file_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 PRIMARY KEY(request_id,file_id),
 FOREIGN KEY(request_id,experience_id,revision_no) REFERENCES evidence_review_requests(id,experience_id,revision_no),
 FOREIGN KEY(file_id,experience_id,revision_no) REFERENCES experience_evidence(id,experience_id,revision_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE evidence_review_commands (
 experience_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 actor_id BIGINT NOT NULL,
 operation VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 result_version BIGINT NOT NULL,
 result_status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 recorded_at DATETIME(6) NOT NULL,
 PRIMARY KEY(experience_id,request_key),
 FOREIGN KEY(experience_id) REFERENCES experiences(id),
 FOREIGN KEY(request_id) REFERENCES evidence_review_requests(id),
 FOREIGN KEY(actor_id) REFERENCES users(id),
 CHECK((operation='SUBMIT' AND result_status='PENDING') OR (operation='WITHDRAW' AND result_status='WITHDRAWN')),
 CHECK(result_version BETWEEN 1 AND 9007199254740991)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
