CREATE TABLE teams (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 scope_id BIGINT NOT NULL, captain_id BIGINT NOT NULL, creation_revision_id BIGINT NOT NULL,
 lifecycle VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'ACTIVE',
 version BIGINT NOT NULL DEFAULT 1, created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 ended_at DATETIME(6) NULL, end_reason VARCHAR(800) NULL,
 UNIQUE KEY uq_team_scope(id,scope_id), KEY ix_team_captain(captain_id,id),
 FOREIGN KEY(scope_id) REFERENCES competition_scopes(id),
 FOREIGN KEY(creation_revision_id,scope_id) REFERENCES competition_revisions(id,scope_id),
 FOREIGN KEY(captain_id) REFERENCES users(id),
 CHECK(version>=1),
 CHECK((lifecycle='ACTIVE' AND ended_at IS NULL AND end_reason IS NULL) OR
       (lifecycle='DISSOLVED' AND ended_at IS NOT NULL AND CHAR_LENGTH(TRIM(end_reason))>0 AND end_reason IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE team_revisions (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, team_id BIGINT NOT NULL,
 revision_no INT NOT NULL DEFAULT 1, name VARCHAR(100) NOT NULL, goal VARCHAR(1000) NOT NULL,
 capacity INT NOT NULL, recruitment_deadline DATETIME(6) NOT NULL,
 review_status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'DRAFT',
 eligibility_acknowledged BOOLEAN NOT NULL,
 UNIQUE KEY uq_team_revision(team_id,revision_no), FOREIGN KEY(team_id) REFERENCES teams(id),
 CHECK(revision_no>=1 AND capacity BETWEEN 1 AND 100),
 CHECK(CHAR_LENGTH(TRIM(name))>0 AND CHAR_LENGTH(TRIM(goal))>0),
 CHECK(review_status='DRAFT' AND eligibility_acknowledged=TRUE)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE team_memberships (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, team_id BIGINT NOT NULL, scope_id BIGINT NOT NULL,
 user_id BIGINT NOT NULL, role_snapshot VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 joined_at DATETIME(6) NOT NULL, left_at DATETIME(6) NULL, end_reason VARCHAR(800) NULL,
 UNIQUE KEY uq_membership_context(id,scope_id,user_id,team_id),
 KEY ix_member_history(user_id,id), FOREIGN KEY(team_id,scope_id) REFERENCES teams(id,scope_id),
 FOREIGN KEY(user_id) REFERENCES users(id), CHECK(role_snapshot='CAPTAIN'),
 CHECK((left_at IS NULL AND end_reason IS NULL) OR
       (left_at>=joined_at AND end_reason IS NOT NULL AND CHAR_LENGTH(TRIM(end_reason))>0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE active_memberships (
 scope_id BIGINT NOT NULL, user_id BIGINT NOT NULL, team_id BIGINT NOT NULL, membership_id BIGINT NOT NULL,
 PRIMARY KEY(scope_id,user_id), UNIQUE KEY uq_active_team_user(team_id,user_id), UNIQUE KEY uq_active_history(membership_id),
 FOREIGN KEY(membership_id,scope_id,user_id,team_id) REFERENCES team_memberships(id,scope_id,user_id,team_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE team_events (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, team_id BIGINT NOT NULL, actor_id BIGINT NOT NULL,
 action VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL, version BIGINT NOT NULL,
 reason VARCHAR(800) NULL, created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 UNIQUE KEY uq_team_event(team_id,version), FOREIGN KEY(team_id) REFERENCES teams(id), FOREIGN KEY(actor_id) REFERENCES users(id),
 CHECK(action IN ('CREATED','DISSOLVED') AND version>=1),
 CHECK((action='CREATED' AND reason IS NULL) OR (action='DISSOLVED' AND reason IS NOT NULL AND CHAR_LENGTH(TRIM(reason))>0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
