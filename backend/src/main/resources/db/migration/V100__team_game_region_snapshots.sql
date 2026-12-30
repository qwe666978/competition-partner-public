-- Bind both live drafts and immutable snapshots to their exact platform parent.
ALTER TABLE team_game_platform_drafts ADD UNIQUE KEY uq_team_platform_parent (team_id,platform_id);
ALTER TABLE team_submission_game_platforms ADD UNIQUE KEY uq_submission_platform_parent (submission_id,team_id,platform_id);

CREATE TABLE team_game_region_drafts (
 team_id BIGINT PRIMARY KEY, platform_id BIGINT NOT NULL, region_id BIGINT NOT NULL,
 FOREIGN KEY(team_id,platform_id) REFERENCES team_game_platform_drafts(team_id,platform_id),
 FOREIGN KEY(region_id,platform_id) REFERENCES matching_game_regions(id,platform_id)
) ENGINE=InnoDB;

CREATE TABLE team_submission_game_regions (
 submission_id BIGINT PRIMARY KEY, team_id BIGINT NOT NULL, platform_id BIGINT NOT NULL, region_id BIGINT NOT NULL,
 code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL, name VARCHAR(60) NOT NULL,
 FOREIGN KEY(submission_id,team_id,platform_id) REFERENCES team_submission_game_platforms(submission_id,team_id,platform_id) ON DELETE CASCADE,
 FOREIGN KEY(region_id,platform_id) REFERENCES matching_game_regions(id,platform_id)
) ENGINE=InnoDB;
