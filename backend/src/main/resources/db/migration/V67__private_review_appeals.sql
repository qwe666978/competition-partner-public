CREATE TABLE review_appeals (
 team_id BIGINT NOT NULL, reviewer_id BIGINT NOT NULL, reviewee_id BIGINT NOT NULL,
 id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 policy_version VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 state VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 reason TEXT NOT NULL, submitted_at DATETIME(6) NOT NULL,
 PRIMARY KEY(team_id,reviewer_id,reviewee_id), UNIQUE(id),
 FOREIGN KEY(team_id,reviewer_id,reviewee_id) REFERENCES review_score_disclosures(team_id,reviewer_id,reviewee_id),
 CHECK(policy_version='REVIEW_APPEAL_SUBMIT_V1'), CHECK(state='SUBMITTED'),
 CHECK(CHAR_LENGTH(reason) BETWEEN 1 AND 2000 AND CHAR_LENGTH(TRIM(reason))>0)
) ENGINE=InnoDB;
