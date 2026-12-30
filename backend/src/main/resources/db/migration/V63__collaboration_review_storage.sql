CREATE TABLE collaboration_reviews (
 team_id BIGINT NOT NULL, reviewer_id BIGINT NOT NULL, reviewee_id BIGINT NOT NULL,
 user_low_id BIGINT NOT NULL, user_high_id BIGINT NOT NULL,
 policy_version VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 submitted_at DATETIME(6) NOT NULL,
 PRIMARY KEY(team_id,reviewer_id,reviewee_id),
 FOREIGN KEY(team_id,user_low_id,user_high_id)
   REFERENCES review_cooperation_windows(team_id,user_low_id,user_high_id),
 CHECK(reviewer_id<>reviewee_id),
 CHECK(user_low_id=LEAST(reviewer_id,reviewee_id) AND user_high_id=GREATEST(reviewer_id,reviewee_id)),
 CHECK(policy_version='P10_V1')
) ENGINE=InnoDB;

CREATE TABLE review_scores (
 team_id BIGINT NOT NULL, reviewer_id BIGINT NOT NULL, reviewee_id BIGINT NOT NULL,
 dimension VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 score TINYINT NOT NULL,
 PRIMARY KEY(team_id,reviewer_id,reviewee_id,dimension),
 FOREIGN KEY(team_id,reviewer_id,reviewee_id)
   REFERENCES collaboration_reviews(team_id,reviewer_id,reviewee_id),
 CHECK(dimension IN ('COMPLETION','COMMUNICATION','PUNCTUALITY','COLLABORATION','RESPONSIBILITY')),
 CHECK(score BETWEEN 1 AND 5)
) ENGINE=InnoDB;
