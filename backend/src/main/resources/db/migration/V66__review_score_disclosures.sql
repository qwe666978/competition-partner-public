CREATE TABLE review_score_disclosures (
 team_id BIGINT NOT NULL, reviewer_id BIGINT NOT NULL, reviewee_id BIGINT NOT NULL,
 policy_version VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 first_displayed_at DATETIME(6) NOT NULL,
 PRIMARY KEY(team_id,reviewer_id,reviewee_id),
 FOREIGN KEY(team_id,reviewer_id,reviewee_id) REFERENCES collaboration_reviews(team_id,reviewer_id,reviewee_id),
 CHECK(policy_version='REVIEW_APPEAL_WINDOW_V1')
) ENGINE=InnoDB;
