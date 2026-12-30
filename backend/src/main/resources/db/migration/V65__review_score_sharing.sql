CREATE TABLE review_score_sharing (
 team_id BIGINT NOT NULL, reviewer_id BIGINT NOT NULL, reviewee_id BIGINT NOT NULL,
 allow_scores BOOLEAN NOT NULL, version BIGINT NOT NULL,
 policy_version VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 recorded_at DATETIME(6) NOT NULL,
 PRIMARY KEY(team_id,reviewer_id,reviewee_id),
 FOREIGN KEY(team_id,reviewer_id,reviewee_id) REFERENCES collaboration_reviews(team_id,reviewer_id,reviewee_id),
 CHECK(allow_scores IN (0,1)), CHECK(version BETWEEN 1 AND 9007199254740991),
 CHECK(policy_version='RECIPIENT_SCORES_V1')
) ENGINE=InnoDB;

CREATE TABLE review_score_sharing_commands (
 team_id BIGINT NOT NULL, reviewer_id BIGINT NOT NULL, reviewee_id BIGINT NOT NULL,
 request_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 allow_scores BOOLEAN NOT NULL, result_version BIGINT NOT NULL, confirmed BOOLEAN NOT NULL,
 policy_version VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 recorded_at DATETIME(6) NOT NULL,
 PRIMARY KEY(team_id,reviewer_id,request_key),
 UNIQUE(team_id,reviewer_id,reviewee_id,result_version),
 FOREIGN KEY(team_id,reviewer_id,reviewee_id) REFERENCES review_score_sharing(team_id,reviewer_id,reviewee_id),
 CHECK(allow_scores IN (0,1)), CHECK(confirmed=1),
 CHECK(result_version BETWEEN 1 AND 9007199254740991), CHECK(policy_version='RECIPIENT_SCORES_V1')
) ENGINE=InnoDB;
