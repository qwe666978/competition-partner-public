CREATE TABLE team_game_drafts (
 team_id BIGINT PRIMARY KEY, game_id BIGINT NOT NULL,
 FOREIGN KEY(team_id) REFERENCES teams(id) ON DELETE CASCADE,
 FOREIGN KEY(game_id) REFERENCES matching_games(id)
) ENGINE=InnoDB;
CREATE TABLE team_submission_games (
 submission_id BIGINT PRIMARY KEY, team_id BIGINT NOT NULL, game_id BIGINT NOT NULL,
 code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL, name VARCHAR(60) NOT NULL,
 FOREIGN KEY(submission_id,team_id) REFERENCES team_recruitment_submissions(id,team_id) ON DELETE CASCADE,
 FOREIGN KEY(game_id) REFERENCES matching_games(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- No backfill: absent rows mean UNKNOWN. No personal data or matching consent is read or changed.
