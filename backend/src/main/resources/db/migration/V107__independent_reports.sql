-- 举报本身只形成待办，处理结果不直接修改账号、竞赛或评分。
CREATE TABLE reports (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    reporter_id BIGINT NOT NULL,
    command_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    kind VARCHAR(18) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    reference_code VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    related_team BIGINT,
    reason TEXT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    assigned_to BIGINT,
    assigned_at DATETIME(6),
    decision_command CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
    outcome VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin,
    explanation TEXT,
    decided_at DATETIME(6),
    UNIQUE KEY uq_report_request(reporter_id,command_id),
    UNIQUE KEY uq_report_result(assigned_to,decision_command),
    KEY ix_report_owner(reporter_id,created_at,id),
    KEY ix_report_inbox(assigned_to,decided_at,created_at,id),
    FOREIGN KEY(reporter_id) REFERENCES users(id),
    FOREIGN KEY(assigned_to) REFERENCES users(id),
    CHECK(kind IN ('USER','TEAM','COMPETITION','REVIEW','PUBLIC_RESUME')),
    CHECK((kind='REVIEW' AND related_team IS NOT NULL AND related_team>0) OR (kind<>'REVIEW' AND related_team IS NULL)),
    CHECK(CHAR_LENGTH(reason) BETWEEN 1 AND 2000),
    CHECK(assigned_to IS NULL OR assigned_to<>reporter_id),
    CHECK((assigned_to IS NULL)=(assigned_at IS NULL)),
    CHECK((outcome IS NULL AND decision_command IS NULL AND explanation IS NULL AND decided_at IS NULL)
       OR (assigned_to IS NOT NULL AND outcome IS NOT NULL AND outcome IN ('NO_ACTION','FOLLOW_UP','INSUFFICIENT')
         AND decision_command IS NOT NULL AND decided_at IS NOT NULL AND explanation IS NOT NULL AND CHAR_LENGTH(explanation) BETWEEN 1 AND 1000))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE report_events (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    report_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    actor_id BIGINT NOT NULL,action VARCHAR(16) NOT NULL,recorded_at DATETIME(6) NOT NULL,
    FOREIGN KEY(report_id) REFERENCES reports(id),FOREIGN KEY(actor_id) REFERENCES users(id),
    KEY ix_report_events(report_id,id),CHECK(action IN ('SUBMIT','CLAIM','READ','DECIDE'))
) ENGINE=InnoDB;
