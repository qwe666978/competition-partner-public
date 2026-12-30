CREATE TABLE skills (
    id BIGINT NOT NULL AUTO_INCREMENT,
    domain VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    code VARCHAR(60) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(60) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (id),
    UNIQUE KEY uq_skills_code (code),
    KEY ix_skills_domain_enabled (domain, enabled, id),
    CONSTRAINT ck_skills_domain CHECK (domain IN ('ACADEMIC','TECHNOLOGY','ENTREPRENEURSHIP','ARTS','SPORTS','ESPORTS'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE user_match_preferences (
    user_id BIGINT NOT NULL,
    time_zone VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'Asia/Shanghai',
    cooperation_mode VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
    version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (user_id),
    CONSTRAINT fk_match_preferences_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT ck_cooperation_mode CHECK (cooperation_mode IS NULL OR cooperation_mode IN ('ONLINE','OFFLINE','HYBRID')),
    CONSTRAINT ck_match_preferences_version CHECK (version >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE user_skills (
    user_id BIGINT NOT NULL,
    skill_id BIGINT NOT NULL,
    level SMALLINT NOT NULL,
    PRIMARY KEY (user_id, skill_id),
    KEY ix_user_skills_skill (skill_id, user_id),
    CONSTRAINT fk_user_skills_owner FOREIGN KEY (user_id) REFERENCES user_match_preferences(user_id) ON DELETE CASCADE,
    CONSTRAINT fk_user_skills_skill FOREIGN KEY (skill_id) REFERENCES skills(id),
    CONSTRAINT ck_user_skills_level CHECK (level BETWEEN 1 AND 5)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE user_preference_tags (
    user_id BIGINT NOT NULL,
    kind VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    code VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (user_id, kind, code),
    CONSTRAINT fk_preference_tags_owner FOREIGN KEY (user_id) REFERENCES user_match_preferences(user_id) ON DELETE CASCADE,
    CONSTRAINT ck_preference_tags_code CHECK (
      (kind='GOAL' AND code IN ('LEARNING','AWARD','PORTFOLIO','LONG_TERM')) OR
      (kind='COOPERATION' AND code IN ('STRUCTURED','FLEXIBLE','REGULAR_UPDATES','ASYNC'))
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE user_availability (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    weekday SMALLINT NOT NULL,
    start_minute SMALLINT NOT NULL,
    end_minute SMALLINT NOT NULL,
    valid_from DATE NULL,
    valid_to DATE NULL,
    PRIMARY KEY (id),
    KEY ix_availability_owner_day (user_id, weekday, start_minute),
    CONSTRAINT fk_availability_owner FOREIGN KEY (user_id) REFERENCES user_match_preferences(user_id) ON DELETE CASCADE,
    CONSTRAINT ck_availability_weekday CHECK (weekday BETWEEN 1 AND 7),
    CONSTRAINT ck_availability_minutes CHECK (start_minute >= 0 AND start_minute < end_minute AND end_minute <= 1440),
    CONSTRAINT ck_availability_dates CHECK (valid_from IS NULL OR valid_to IS NULL OR valid_from <= valid_to)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Migrate existing local users. A missing preference remains unknown, never a full match.
INSERT INTO user_match_preferences(user_id) SELECT id FROM users;

-- Initial editable taxonomy, not real user data, proof, levels or matching outcomes.
INSERT INTO skills(domain,code,name) VALUES
('ACADEMIC','LITERATURE_REVIEW','文献检索'),
('ACADEMIC','DATA_ANALYSIS','数据分析'),
('ACADEMIC','ACADEMIC_WRITING','学术写作'),
('TECHNOLOGY','JAVA','Java'),
('TECHNOLOGY','VUE','Vue'),
('TECHNOLOGY','HARDWARE_PROTOTYPING','硬件原型'),
('ENTREPRENEURSHIP','MARKET_RESEARCH','市场调研'),
('ENTREPRENEURSHIP','BUSINESS_ANALYSIS','商业分析'),
('ENTREPRENEURSHIP','PITCHING','路演表达'),
('ARTS','GRAPHIC_DESIGN','视觉设计'),
('ARTS','MODELING_3D','三维建模'),
('ARTS','PHOTOGRAPHY','摄影'),
('SPORTS','ENDURANCE','体能耐力'),
('SPORTS','COORDINATION','协调控制'),
('SPORTS','SPORTS_ANALYSIS','运动分析'),
('ESPORTS','TACTICAL_ANALYSIS','战术分析'),
('ESPORTS','TEAM_COMMUNICATION','团队沟通'),
('ESPORTS','REPLAY_REVIEW','复盘分析');
