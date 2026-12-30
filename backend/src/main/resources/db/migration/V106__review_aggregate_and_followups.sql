-- 首轮结案不可覆写。另存一次独立复核，仅复核授权人可以提交或撤销本次授权。
CREATE TABLE review_reconsiderations (
    appeal_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    statement_text TEXT NOT NULL,
    authorized BOOLEAN NOT NULL,
    version BIGINT NOT NULL,
    requested_at DATETIME(6) NOT NULL,
    assigned_to BIGINT,
    assigned_at DATETIME(6),
    outcome VARCHAR(24),
    explanation TEXT,
    decided_at DATETIME(6),
    FOREIGN KEY(appeal_id) REFERENCES review_appeal_decisions(appeal_id),
    FOREIGN KEY(assigned_to) REFERENCES users(id),
    KEY ix_reconsideration_queue(assigned_to,authorized,decided_at,requested_at),
    CHECK(version>0 AND authorized IN (0,1)),
    CHECK(CHAR_LENGTH(statement_text) BETWEEN 1 AND 2000),
    CHECK((assigned_to IS NULL)=(assigned_at IS NULL)),
    CHECK((outcome IS NULL AND explanation IS NULL AND decided_at IS NULL)
       OR (outcome IS NOT NULL AND outcome IN ('KEEP_RULES','HIDE_RECEIVED') AND assigned_to IS NOT NULL
        AND authorized=1 AND explanation IS NOT NULL AND CHAR_LENGTH(explanation) BETWEEN 1 AND 1000 AND decided_at IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE review_appeal_supplements (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    appeal_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    private_note TEXT NOT NULL,
    authorized BOOLEAN NOT NULL,
    version BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    FOREIGN KEY(appeal_id) REFERENCES review_appeals(id),
    CHECK(authorized IN (0,1) AND version>0 AND CHAR_LENGTH(private_note) BETWEEN 1 AND 2000),
    KEY ix_appeal_note(appeal_id,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE review_followup_audit (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    appeal_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    actor_id BIGINT NOT NULL,
    action VARCHAR(32) NOT NULL,
    note_id BIGINT,
    recorded_at DATETIME(6) NOT NULL,
    command_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
    body_digest BINARY(32),
    FOREIGN KEY(appeal_id) REFERENCES review_appeals(id),
    FOREIGN KEY(actor_id) REFERENCES users(id),
    FOREIGN KEY(note_id) REFERENCES review_appeal_supplements(id),
    UNIQUE KEY uq_followup_actor_command(actor_id,command_key),
    KEY ix_followup_history(appeal_id,recorded_at)
) ENGINE=InnoDB;

-- 两层单独授权；关闭单条对方展示、关闭公开页或失去成年资格后旧授权不再生效。
CREATE TABLE review_summary_grants (
    team_id BIGINT NOT NULL, reviewer_id BIGINT NOT NULL, reviewee_id BIGINT NOT NULL,
    version BIGINT NOT NULL, enabled BOOLEAN NOT NULL, sharing_version BIGINT NOT NULL,
    eligibility_version BIGINT NOT NULL, updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY(team_id,reviewer_id,reviewee_id),
    FOREIGN KEY(team_id,reviewer_id,reviewee_id) REFERENCES collaboration_reviews(team_id,reviewer_id,reviewee_id),
    KEY ix_summary_target(reviewee_id,enabled,reviewer_id,team_id),
    CHECK(enabled IN (0,1) AND version>0 AND sharing_version>=0 AND eligibility_version>=0)
) ENGINE=InnoDB;

CREATE TABLE review_summary_preferences (
    owner_id BIGINT PRIMARY KEY,
    version BIGINT NOT NULL, enabled BOOLEAN NOT NULL, profile_generation BIGINT NOT NULL,
    eligibility_version BIGINT NOT NULL, updated_at DATETIME(6) NOT NULL,
    FOREIGN KEY(owner_id) REFERENCES users(id),
    CHECK(enabled IN (0,1) AND version>0 AND profile_generation>=0 AND eligibility_version>=0)
) ENGINE=InnoDB;
