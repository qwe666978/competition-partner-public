CREATE TABLE team_matching_draft_tags (
 team_id BIGINT NOT NULL,
 kind VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 code VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 PRIMARY KEY(team_id,kind,code),
 FOREIGN KEY(team_id) REFERENCES teams(id) ON DELETE CASCADE,
 CHECK((kind='GOAL' AND code IN ('LEARNING','AWARD','PORTFOLIO','LONG_TERM')) OR
       (kind='COOPERATION' AND code IN ('STRUCTURED','FLEXIBLE','REGULAR_UPDATES','ASYNC')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE team_submission_matching_tags (
 submission_id BIGINT NOT NULL,
 team_id BIGINT NOT NULL,
 kind VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 code VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 PRIMARY KEY(submission_id,kind,code),
 FOREIGN KEY(submission_id,team_id) REFERENCES team_recruitment_submissions(id,team_id) ON DELETE CASCADE,
 CHECK((kind='GOAL' AND code IN ('LEARNING','AWARD','PORTFOLIO','LONG_TERM')) OR
       (kind='COOPERATION' AND code IN ('STRUCTURED','FLEXIBLE','REGULAR_UPDATES','ASYNC')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- Do not infer tags from existing free text. No backfill.
