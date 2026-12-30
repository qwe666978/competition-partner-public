-- NULL keeps a pre-migration team's original source effective, without rewriting its history.
ALTER TABLE teams ADD working_revision_id BIGINT NULL,
 ADD CONSTRAINT fk_team_working_source FOREIGN KEY(working_revision_id,scope_id)
 REFERENCES competition_revisions(id,scope_id);

CREATE TABLE team_source_migrations (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 team_id BIGINT NOT NULL, scope_id BIGINT NOT NULL, actor_id BIGINT NOT NULL,
 from_revision_id BIGINT NOT NULL, to_revision_id BIGINT NOT NULL,
 team_version BIGINT NOT NULL, reason VARCHAR(800) NOT NULL,
 eligibility_acknowledged BOOLEAN NOT NULL, confirmed BOOLEAN NOT NULL,
 created_at DATETIME(6) NOT NULL,
 UNIQUE KEY uq_team_source_version(team_id,team_version),
 FOREIGN KEY(team_id,scope_id) REFERENCES teams(id,scope_id),
 FOREIGN KEY(from_revision_id,scope_id) REFERENCES competition_revisions(id,scope_id),
 FOREIGN KEY(to_revision_id,scope_id) REFERENCES competition_revisions(id,scope_id),
 FOREIGN KEY(actor_id) REFERENCES users(id),
 CHECK(team_version>=2 AND from_revision_id<>to_revision_id),
 CHECK(CHAR_LENGTH(TRIM(reason))>0 AND eligibility_acknowledged=TRUE AND confirmed=TRUE)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
