-- V53's generated constraint names were checked on the real V54 MySQL schema.
ALTER TABLE evidence_review_requests
 DROP CHECK evidence_review_requests_chk_1,
 DROP CHECK evidence_review_requests_chk_4,
 ADD CONSTRAINT chk_evidence_review_status CHECK(status IN ('PENDING','WITHDRAWN','APPROVED','REJECTED')),
 ADD CONSTRAINT chk_evidence_review_withdrawal CHECK(
   (status='WITHDRAWN' AND withdrawn_at IS NOT NULL) OR (status<>'WITHDRAWN' AND withdrawn_at IS NULL)),
 ADD CONSTRAINT chk_evidence_review_closed_assignee CHECK(
   status NOT IN ('APPROVED','REJECTED') OR (reviewer_id IS NOT NULL AND claimed_at IS NOT NULL)),
 ADD reserved_target CHAR(36) CHARACTER SET ascii COLLATE ascii_bin GENERATED ALWAYS AS
   (CASE WHEN status IN ('PENDING','APPROVED') THEN COALESCE(award_id,'EXPERIENCE') ELSE NULL END) STORED,
 ADD UNIQUE KEY uq_evidence_review_reserved(experience_id,revision_no,reserved_target),
 ADD UNIQUE KEY uq_evidence_review_decision_parent(id,reviewer_id,status,version);

CREATE TABLE evidence_review_decisions (
 request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
 reviewer_id BIGINT NOT NULL,
 request_version BIGINT NOT NULL,
 decision VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 note VARCHAR(1000) NOT NULL,
 source_type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 reviewed_at DATETIME(6) NOT NULL,
 UNIQUE KEY uq_evidence_decision_receipt(request_id,reviewer_id,request_version,decision),
 FOREIGN KEY(request_id,reviewer_id,decision,request_version)
   REFERENCES evidence_review_requests(id,reviewer_id,status,version),
 CHECK(decision IN ('APPROVED','REJECTED')),
 CHECK(request_version BETWEEN 1 AND 9007199254740991),
 CHECK(CHAR_LENGTH(note) BETWEEN 1 AND 1000),
 CHECK(source_type='MATERIAL_REVIEW')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE evidence_decision_commands (
 actor_id BIGINT NOT NULL,
 request_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 result_version BIGINT NOT NULL,
 result_status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 recorded_at DATETIME(6) NOT NULL,
 PRIMARY KEY(actor_id,request_key),
 FOREIGN KEY(request_id,actor_id,result_version,result_status)
   REFERENCES evidence_review_decisions(request_id,reviewer_id,request_version,decision)
) ENGINE=InnoDB;

ALTER TABLE evidence_review_access_audit
 DROP CHECK evidence_review_access_audit_chk_1,
 DROP CHECK evidence_review_access_audit_chk_2,
 ADD CONSTRAINT chk_evidence_audit_action CHECK(action IN ('CLAIM','DETAIL','DOWNLOAD','DECIDE')),
 ADD CONSTRAINT chk_evidence_audit_file CHECK(
   (action='DOWNLOAD' AND file_id IS NOT NULL) OR (action IN ('CLAIM','DETAIL','DECIDE') AND file_id IS NULL));
