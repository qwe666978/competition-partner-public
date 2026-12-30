ALTER TABLE team_revisions
 ADD cooperation_mode VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
 ADD city_text VARCHAR(100) NULL,
 ADD CONSTRAINT ck_team_cooperation CHECK(cooperation_mode IS NULL OR cooperation_mode IN ('ONLINE','OFFLINE','HYBRID'));
CREATE TABLE team_positions (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, team_id BIGINT NOT NULL,
 code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 title VARCHAR(100) NOT NULL, target_count INT NOT NULL, requirements_text VARCHAR(1000) NULL,
 UNIQUE KEY uq_team_position_code(team_id,code), UNIQUE KEY uq_team_position_context(id,team_id),
 FOREIGN KEY(team_id) REFERENCES teams(id), CHECK(target_count BETWEEN 1 AND 100),
 CHECK(CHAR_LENGTH(TRIM(title))>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE team_position_skills (
 position_id BIGINT NOT NULL, skill_id BIGINT NOT NULL, required_level INT NOT NULL,
 importance INT NOT NULL, hard_required BOOLEAN NOT NULL,
 PRIMARY KEY(position_id,skill_id), FOREIGN KEY(position_id) REFERENCES team_positions(id),
 FOREIGN KEY(skill_id) REFERENCES skills(id), CHECK(required_level BETWEEN 1 AND 5), CHECK(importance BETWEEN 1 AND 10)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
ALTER TABLE team_memberships ADD position_id BIGINT NULL,
 ADD CONSTRAINT fk_membership_position FOREIGN KEY(position_id,team_id) REFERENCES team_positions(id,team_id);
CREATE TABLE team_draft_events (
 team_id BIGINT NOT NULL, version BIGINT NOT NULL, actor_id BIGINT NOT NULL,
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 PRIMARY KEY(team_id,version), FOREIGN KEY(team_id) REFERENCES teams(id), FOREIGN KEY(actor_id) REFERENCES users(id), CHECK(version>=2)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
