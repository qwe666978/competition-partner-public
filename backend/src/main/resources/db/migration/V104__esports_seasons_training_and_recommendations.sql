-- New, opt-in data only. A season owns a fixed ordered scale, with at most one active scale per game.
CREATE TABLE esports_seasons (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    game_id BIGINT NOT NULL,
    code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(60) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    version BIGINT NOT NULL DEFAULT 1,
    active_marker TINYINT GENERATED ALWAYS AS (IF(enabled=1,1,NULL)) STORED,
    UNIQUE (game_id,code), UNIQUE (id,game_id), UNIQUE (game_id,active_marker),
    FOREIGN KEY (game_id) REFERENCES matching_games(id),
    CHECK (version>0 AND enabled IN (0,1))
) ENGINE=InnoDB;

CREATE TABLE esports_tiers (
    season_id BIGINT NOT NULL,
    tier INT NOT NULL,
    name VARCHAR(60) NOT NULL,
    PRIMARY KEY (season_id,tier),
    UNIQUE (season_id,name),
    FOREIGN KEY (season_id) REFERENCES esports_seasons(id),
    CHECK (tier BETWEEN 1 AND 50)
) ENGINE=InnoDB;

CREATE TABLE esports_roles (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    game_id BIGINT NOT NULL,
    code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(60) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    version BIGINT NOT NULL DEFAULT 1,
    UNIQUE (game_id,code), UNIQUE (id,game_id),
    FOREIGN KEY (game_id) REFERENCES matching_games(id),
    CHECK (version>0 AND enabled IN (0,1))
) ENGINE=InnoDB;

CREATE TABLE esports_catalog_changes (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    game_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    kind VARCHAR(12) NOT NULL,
    ref_id BIGINT NOT NULL,
    version BIGINT NOT NULL,
    enabled BOOLEAN NOT NULL,
    reason VARCHAR(400) NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    UNIQUE (kind,ref_id,version),
    FOREIGN KEY (game_id) REFERENCES matching_games(id),
    FOREIGN KEY (actor_id) REFERENCES users(id),
    CHECK (kind IN ('ROLE','SEASON') AND version>0 AND enabled IN (0,1))
) ENGINE=InnoDB;

CREATE TABLE user_esports_profiles (
    user_id BIGINT NOT NULL,
    region_id BIGINT NOT NULL,
    platform_id BIGINT NOT NULL,
    game_id BIGINT NOT NULL,
    version BIGINT NOT NULL,
    role_mode VARCHAR(12) NOT NULL,
    season_id BIGINT NULL,
    tier INT NULL,
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (user_id,region_id), UNIQUE (user_id,region_id,game_id),
    FOREIGN KEY (user_id) REFERENCES users(id),
    FOREIGN KEY (region_id,platform_id) REFERENCES matching_game_regions(id,platform_id),
    FOREIGN KEY (platform_id,game_id) REFERENCES matching_game_platforms(id,game_id),
    FOREIGN KEY (season_id,game_id) REFERENCES esports_seasons(id,game_id),
    FOREIGN KEY (season_id,tier) REFERENCES esports_tiers(season_id,tier),
    CHECK (version>0 AND role_mode IN ('UNKNOWN','ANY','SELECTED')),
    CHECK ((season_id IS NULL)=(tier IS NULL))
) ENGINE=InnoDB;

CREATE TABLE user_esports_roles (
    user_id BIGINT NOT NULL,
    region_id BIGINT NOT NULL,
    game_id BIGINT NOT NULL,
    role_id BIGINT NOT NULL,
    PRIMARY KEY (user_id,region_id,role_id),
    FOREIGN KEY (user_id,region_id,game_id) REFERENCES user_esports_profiles(user_id,region_id,game_id),
    FOREIGN KEY (role_id,game_id) REFERENCES esports_roles(id,game_id)
) ENGINE=InnoDB;

-- Versioned grants never inherit a previous permission to use data in a private preview.
CREATE TABLE user_esports_permissions (
    user_id BIGINT PRIMARY KEY,
    version BIGINT NOT NULL,
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    FOREIGN KEY (user_id) REFERENCES users(id),
    CHECK (version>0)
) ENGINE=InnoDB;

CREATE TABLE user_esports_grants (
    user_id BIGINT NOT NULL,
    feature VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    source_version BIGINT NOT NULL,
    share_summary BOOLEAN NOT NULL,
    PRIMARY KEY (user_id,feature),
    FOREIGN KEY (user_id) REFERENCES user_esports_permissions(user_id),
    CHECK (share_summary IN (0,1) AND source_version>=0),
    CHECK (feature IN ('GAME','PLATFORM','REGION','ROLE','RANK','TIME','GOAL','COMMUNICATION'))
) ENGINE=InnoDB;

CREATE TABLE team_esports_requirements (
    team_id BIGINT NOT NULL,
    position_id BIGINT PRIMARY KEY,
    FOREIGN KEY (position_id,team_id) REFERENCES team_positions(id,team_id) ON DELETE CASCADE,
    game_id BIGINT NOT NULL,
    region_id BIGINT NOT NULL,
    role_mode VARCHAR(12) NOT NULL,
    play_role_id BIGINT NULL,
    required_role BOOLEAN NOT NULL,
    season_id BIGINT NULL,
    min_tier INT NULL,
    max_tier INT NULL,
    target_tier INT NULL,
    FOREIGN KEY (region_id) REFERENCES matching_game_regions(id),
    FOREIGN KEY (game_id) REFERENCES matching_games(id),
    FOREIGN KEY (play_role_id,game_id) REFERENCES esports_roles(id,game_id),
    FOREIGN KEY (season_id,game_id) REFERENCES esports_seasons(id,game_id),
    FOREIGN KEY (season_id,min_tier) REFERENCES esports_tiers(season_id,tier),
    FOREIGN KEY (season_id,max_tier) REFERENCES esports_tiers(season_id,tier),
    FOREIGN KEY (season_id,target_tier) REFERENCES esports_tiers(season_id,tier),
    CHECK (required_role IN (0,1) AND
       ((role_mode IN ('UNKNOWN','ANY') AND play_role_id IS NULL AND required_role=0)
         OR (role_mode='SELECTED' AND play_role_id IS NOT NULL))),
    CHECK ((season_id IS NULL AND min_tier IS NULL AND max_tier IS NULL AND target_tier IS NULL)
        OR (season_id IS NOT NULL AND min_tier IS NOT NULL AND max_tier IS NOT NULL
          AND min_tier<=max_tier AND (target_tier IS NULL OR target_tier BETWEEN min_tier AND max_tier)))
) ENGINE=InnoDB;

CREATE TABLE team_submission_esports (
    submission_id BIGINT NOT NULL,
    position_id BIGINT NOT NULL,
    PRIMARY KEY (submission_id,position_id),
    FOREIGN KEY (submission_id,position_id) REFERENCES team_submission_positions(submission_id,position_id) ON DELETE CASCADE,
    FOREIGN KEY (submission_id) REFERENCES team_submission_game_regions(submission_id) ON DELETE CASCADE,
    game_id BIGINT NOT NULL,
    region_id BIGINT NOT NULL,
    role_mode VARCHAR(12) NOT NULL,
    play_role_id BIGINT NULL,
    required_role BOOLEAN NOT NULL,
    season_id BIGINT NULL,
    min_tier INT NULL,
    max_tier INT NULL,
    target_tier INT NULL,
    FOREIGN KEY (region_id) REFERENCES matching_game_regions(id),
    FOREIGN KEY (game_id) REFERENCES matching_games(id),
    FOREIGN KEY (play_role_id,game_id) REFERENCES esports_roles(id,game_id),
    FOREIGN KEY (season_id,game_id) REFERENCES esports_seasons(id,game_id),
    FOREIGN KEY (season_id,min_tier) REFERENCES esports_tiers(season_id,tier),
    FOREIGN KEY (season_id,max_tier) REFERENCES esports_tiers(season_id,tier),
    FOREIGN KEY (season_id,target_tier) REFERENCES esports_tiers(season_id,tier),
    CHECK (required_role IN (0,1) AND
       ((role_mode IN ('UNKNOWN','ANY') AND play_role_id IS NULL AND required_role=0)
         OR (role_mode='SELECTED' AND play_role_id IS NOT NULL))),
    CHECK ((season_id IS NULL AND min_tier IS NULL AND max_tier IS NULL AND target_tier IS NULL)
        OR (season_id IS NOT NULL AND min_tier IS NOT NULL AND max_tier IS NOT NULL
          AND min_tier<=max_tier AND (target_tier IS NULL OR target_tier BETWEEN min_tier AND max_tier)))
) ENGINE=InnoDB;
