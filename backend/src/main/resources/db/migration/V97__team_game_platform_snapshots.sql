-- Composite parent keys let the database reject cross-game draft and snapshot associations.
ALTER TABLE team_game_drafts ADD UNIQUE KEY uq_team_game_parent (team_id,game_id);
ALTER TABLE team_submission_games ADD UNIQUE KEY uq_submission_game_parent (submission_id,team_id,game_id);

CREATE TABLE team_game_platform_drafts (
 team_id BIGINT PRIMARY KEY, game_id BIGINT NOT NULL, platform_id BIGINT NOT NULL,
 FOREIGN KEY(team_id,game_id) REFERENCES team_game_drafts(team_id,game_id),
 FOREIGN KEY(platform_id,game_id) REFERENCES matching_game_platforms(id,game_id)
) ENGINE=InnoDB;

CREATE TABLE team_submission_game_platforms (
 submission_id BIGINT PRIMARY KEY, team_id BIGINT NOT NULL, game_id BIGINT NOT NULL, platform_id BIGINT NOT NULL,
 code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL, name VARCHAR(60) NOT NULL,
 FOREIGN KEY(submission_id,team_id,game_id) REFERENCES team_submission_games(submission_id,team_id,game_id) ON DELETE CASCADE,
 FOREIGN KEY(platform_id,game_id) REFERENCES matching_game_platforms(id,game_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- No backfill or consent changes. Absent rows mean UNKNOWN. Clear the child explicitly before changing its game.
