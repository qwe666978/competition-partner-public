CREATE TABLE user_blocks (
 owner_user_id BIGINT NOT NULL, target_user_id BIGINT NOT NULL, created_at DATETIME(6) NOT NULL,
 PRIMARY KEY(owner_user_id,target_user_id), KEY ix_block_target(target_user_id,owner_user_id),
 FOREIGN KEY(owner_user_id) REFERENCES users(id), FOREIGN KEY(target_user_id) REFERENCES users(id),
 CHECK(owner_user_id<>target_user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE team_requests (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 team_id BIGINT NOT NULL, scope_id BIGINT NOT NULL, submission_id BIGINT NOT NULL,
 applicant_id BIGINT NOT NULL, recipient_id BIGINT NOT NULL, position_id BIGINT NOT NULL,
 request_type VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'APPLY',
 message VARCHAR(800) NOT NULL, eligibility_acknowledged BOOLEAN NOT NULL,
 state VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING',
 version BIGINT NOT NULL DEFAULT 1, created_at DATETIME(6) NOT NULL, expires_at DATETIME(6) NOT NULL,
 closed_at DATETIME(6) NULL, closed_by BIGINT NULL, close_reason VARCHAR(800) NULL,
 UNIQUE KEY uq_team_request_context(id,team_id,applicant_id), KEY ix_request_applicant(applicant_id,id),
 KEY ix_request_team(team_id,state,id),
 FOREIGN KEY(team_id,scope_id) REFERENCES teams(id,scope_id),
 FOREIGN KEY(submission_id,team_id) REFERENCES team_recruitment_submissions(id,team_id),
 FOREIGN KEY(submission_id,position_id) REFERENCES team_submission_positions(submission_id,position_id),
 FOREIGN KEY(applicant_id) REFERENCES users(id), FOREIGN KEY(recipient_id) REFERENCES users(id),
 FOREIGN KEY(closed_by) REFERENCES users(id),
 CHECK(request_type='APPLY' AND applicant_id<>recipient_id AND eligibility_acknowledged=TRUE),
 CHECK(CHAR_LENGTH(TRIM(message))>0 AND expires_at>created_at),
 CHECK((state='PENDING' AND version=1 AND closed_at IS NULL AND closed_by IS NULL AND close_reason IS NULL) OR
   (state='WITHDRAWN' AND version=2 AND closed_at>=created_at AND closed_at IS NOT NULL AND closed_by=applicant_id
     AND closed_by IS NOT NULL AND close_reason IS NOT NULL AND CHAR_LENGTH(TRIM(close_reason))>0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE pending_team_requests (
 team_id BIGINT NOT NULL, applicant_id BIGINT NOT NULL, request_id BIGINT NOT NULL,
 PRIMARY KEY(team_id,applicant_id), UNIQUE KEY uq_pending_request(request_id),
 FOREIGN KEY(request_id,team_id,applicant_id) REFERENCES team_requests(id,team_id,applicant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE team_request_events (
 request_id BIGINT NOT NULL, version BIGINT NOT NULL, actor_id BIGINT NOT NULL,
 action VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL, reason VARCHAR(800) NULL,
 created_at DATETIME(6) NOT NULL, PRIMARY KEY(request_id,version),
 FOREIGN KEY(request_id) REFERENCES team_requests(id), FOREIGN KEY(actor_id) REFERENCES users(id),
 CHECK((action='SUBMITTED' AND version=1 AND reason IS NULL) OR
   (action='WITHDRAWN' AND version=2 AND reason IS NOT NULL AND CHAR_LENGTH(TRIM(reason))>0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
