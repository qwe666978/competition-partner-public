CREATE TABLE captain_transfers (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 team_id BIGINT NOT NULL, scope_id BIGINT NOT NULL,
 from_user_id BIGINT NOT NULL, to_user_id BIGINT NOT NULL,
 from_membership_id BIGINT NOT NULL, to_membership_id BIGINT NOT NULL,
 team_version BIGINT NOT NULL, version BIGINT NOT NULL DEFAULT 1,
 state VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING',
 message VARCHAR(800) NOT NULL, created_at DATETIME(6) NOT NULL, expires_at DATETIME(6) NOT NULL,
 closed_at DATETIME(6) NULL, closed_by BIGINT NULL, close_reason VARCHAR(800) NULL,
 pending_team BIGINT GENERATED ALWAYS AS (CASE WHEN state='PENDING' THEN team_id ELSE NULL END) STORED,
 UNIQUE KEY uq_pending_captain_transfer(pending_team), KEY ix_transfer_sender(from_user_id,id), KEY ix_transfer_recipient(to_user_id,id),
 FOREIGN KEY(team_id,scope_id) REFERENCES teams(id,scope_id),
 FOREIGN KEY(from_membership_id,scope_id,from_user_id,team_id) REFERENCES team_memberships(id,scope_id,user_id,team_id),
 FOREIGN KEY(to_membership_id,scope_id,to_user_id,team_id) REFERENCES team_memberships(id,scope_id,user_id,team_id),
 FOREIGN KEY(closed_by) REFERENCES users(id),
 CHECK(from_user_id<>to_user_id AND team_version>=1 AND CHAR_LENGTH(TRIM(message))>0),
 CHECK(expires_at=DATE_ADD(created_at,INTERVAL 24 HOUR)),
 CHECK((state='PENDING' AND version=1 AND closed_at IS NULL AND closed_by IS NULL AND close_reason IS NULL) OR
  (state IN ('WITHDRAWN','REJECTED','EXPIRED','INVALIDATED') AND version=2 AND closed_at>=created_at
   AND closed_at IS NOT NULL AND closed_by IS NOT NULL AND close_reason IS NOT NULL AND CHAR_LENGTH(TRIM(close_reason))>0
   AND ((state='WITHDRAWN' AND closed_by=from_user_id) OR (state='REJECTED' AND closed_by=to_user_id) OR state IN ('EXPIRED','INVALIDATED'))))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE captain_transfer_events (
 transfer_id BIGINT NOT NULL, version BIGINT NOT NULL, actor_id BIGINT NOT NULL,
 action VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL, reason VARCHAR(800) NULL,
 created_at DATETIME(6) NOT NULL, PRIMARY KEY(transfer_id,version),
 FOREIGN KEY(transfer_id) REFERENCES captain_transfers(id), FOREIGN KEY(actor_id) REFERENCES users(id),
 CHECK((version=1 AND action='CREATED' AND reason IS NULL) OR
 (version=2 AND action IN ('WITHDRAWN','REJECTED','EXPIRED','INVALIDATED') AND reason IS NOT NULL AND CHAR_LENGTH(TRIM(reason))>0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
