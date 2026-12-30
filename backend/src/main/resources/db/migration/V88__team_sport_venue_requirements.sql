CREATE TABLE team_sport_venue_drafts (
    team_id BIGINT PRIMARY KEY,
    city_id BIGINT NOT NULL,
    UNIQUE KEY uq_team_venue_city (team_id,city_id),
    FOREIGN KEY(team_id) REFERENCES teams(id) ON DELETE CASCADE,
    FOREIGN KEY(city_id) REFERENCES matching_cities(id)
) ENGINE=InnoDB;
CREATE TABLE team_sport_venue_choices (
    team_id BIGINT NOT NULL, city_id BIGINT NOT NULL, venue_id BIGINT NOT NULL,
    slot TINYINT NOT NULL,
    PRIMARY KEY(team_id,venue_id),
    UNIQUE KEY uq_team_venue_slot (team_id,slot),
    FOREIGN KEY(team_id,city_id) REFERENCES team_sport_venue_drafts(team_id,city_id) ON DELETE CASCADE,
    FOREIGN KEY(venue_id,city_id) REFERENCES matching_sport_venues(id,city_id),
    CHECK(slot BETWEEN 1 AND 5)
) ENGINE=InnoDB;
CREATE TABLE team_submission_sport_venues (
    submission_id BIGINT PRIMARY KEY, team_id BIGINT NOT NULL, city_id BIGINT NOT NULL,
    region_name VARCHAR(60) NOT NULL, city_name VARCHAR(60) NOT NULL,
    UNIQUE KEY uq_submission_venue_city (submission_id,city_id),
    FOREIGN KEY(submission_id,team_id) REFERENCES team_recruitment_submissions(id,team_id) ON DELETE CASCADE,
    FOREIGN KEY(city_id) REFERENCES matching_cities(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE team_submission_sport_venue_choices (
    submission_id BIGINT NOT NULL, city_id BIGINT NOT NULL, venue_id BIGINT NOT NULL,
    slot TINYINT NOT NULL,
    code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(60) NOT NULL,
    PRIMARY KEY(submission_id,venue_id),
    UNIQUE KEY uq_submission_venue_slot (submission_id,slot),
    FOREIGN KEY(submission_id,city_id) REFERENCES team_submission_sport_venues(submission_id,city_id) ON DELETE CASCADE,
    FOREIGN KEY(venue_id,city_id) REFERENCES matching_sport_venues(id,city_id),
    CHECK(slot BETWEEN 1 AND 5)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- Absence means UNKNOWN; no inferred locations, user consent or public backfill.
