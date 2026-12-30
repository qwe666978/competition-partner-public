CREATE TABLE categories (
    code VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(40) NOT NULL,
    sort_order SMALLINT NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT INTO categories(code,name,sort_order) VALUES
 ('ACADEMIC','学术知识',1),('TECHNOLOGY','科技创新',2),('ENTREPRENEURSHIP','创新创业',3),
 ('ARTS','艺术设计',4),('SPORTS','体育竞技',5),('ESPORTS','电竞竞技',6),('OTHER','其他竞赛',7);

CREATE TABLE competition_series (
    id BIGINT NOT NULL AUTO_INCREMENT,
    owner_user_id BIGINT NOT NULL,
    name VARCHAR(160) COLLATE utf8mb4_0900_as_cs NOT NULL,
    organizer VARCHAR(160) COLLATE utf8mb4_0900_as_cs NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uq_competition_series_identity (owner_user_id,name,organizer),
    UNIQUE KEY uq_competition_series_owner (id,owner_user_id),
    CONSTRAINT fk_competition_series_owner FOREIGN KEY (owner_user_id) REFERENCES users(id),
    CONSTRAINT ck_competition_series_names CHECK (CHAR_LENGTH(name)>0 AND CHAR_LENGTH(organizer)>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE competition_events (
    id BIGINT NOT NULL AUTO_INCREMENT,
    series_id BIGINT NOT NULL,
    owner_user_id BIGINT NOT NULL,
    edition_code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    edition_name VARCHAR(100) COLLATE utf8mb4_0900_as_cs NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uq_competition_event_edition (series_id,edition_code),
    UNIQUE KEY uq_competition_event_owner (id,owner_user_id),
    CONSTRAINT fk_competition_event_series FOREIGN KEY (series_id,owner_user_id)
      REFERENCES competition_series(id,owner_user_id),
    CONSTRAINT ck_competition_event_edition CHECK (CHAR_LENGTH(edition_code)>0 AND CHAR_LENGTH(edition_name)>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE competition_scopes (
    id BIGINT NOT NULL AUTO_INCREMENT,
    event_id BIGINT NOT NULL,
    owner_user_id BIGINT NOT NULL,
    scope_code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    scope_name VARCHAR(100) NULL,
    publication_status VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'UNPUBLISHED',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uq_competition_scope_code (event_id,scope_code),
    UNIQUE KEY uq_competition_scope_owner (id,owner_user_id),
    CONSTRAINT fk_competition_scope_event FOREIGN KEY (event_id,owner_user_id)
      REFERENCES competition_events(id,owner_user_id),
    CONSTRAINT ck_competition_scope_name CHECK (
      (scope_code='MAIN' AND scope_name IS NULL) OR
      (scope_code<>'MAIN' AND scope_name IS NOT NULL AND CHAR_LENGTH(scope_name)>0)),
    CONSTRAINT ck_competition_publication CHECK (publication_status IN ('UNPUBLISHED','PUBLISHED','SUSPENDED','ARCHIVED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE competition_revisions (
    id BIGINT NOT NULL AUTO_INCREMENT,
    scope_id BIGINT NOT NULL,
    revision_no INT NOT NULL DEFAULT 1,
    submitted_by BIGINT NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    review_status VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'DRAFT',
    title VARCHAR(160) NOT NULL,
    category_code VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    summary TEXT NULL,
    eligibility_text TEXT NULL,
    entry_mode VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    min_members SMALLINT NULL,
    max_members SMALLINT NULL,
    location_mode VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    location_text VARCHAR(200) NULL,
    registration_opens_at DATETIME(6) NULL,
    registration_closes_at DATETIME(6) NULL,
    starts_at DATETIME(6) NULL,
    ends_at DATETIME(6) NULL,
    time_zone VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    source_observed_at DATETIME(6) NULL,
    source_verified_at DATETIME(6) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uq_competition_revision_number (scope_id,revision_no),
    KEY ix_competition_revision_owner_time (submitted_by,updated_at,id),
    CONSTRAINT fk_competition_revision_scope FOREIGN KEY (scope_id,submitted_by)
      REFERENCES competition_scopes(id,owner_user_id),
    CONSTRAINT fk_competition_revision_category FOREIGN KEY (category_code) REFERENCES categories(code),
    CONSTRAINT ck_competition_revision_version CHECK (version>=0 AND revision_no>=1),
    CONSTRAINT ck_competition_review_status CHECK (review_status IN ('DRAFT','PENDING','APPROVED','REJECTED','WITHDRAWN')),
    CONSTRAINT ck_competition_revision_text CHECK (
      CHAR_LENGTH(title)>0 AND (summary IS NULL OR CHAR_LENGTH(summary)<=4000)
      AND (eligibility_text IS NULL OR CHAR_LENGTH(eligibility_text)<=2000)),
    CONSTRAINT ck_competition_members CHECK (
      (entry_mode='UNKNOWN' AND min_members IS NULL AND max_members IS NULL) OR
      (entry_mode='INDIVIDUAL' AND min_members IS NOT NULL AND max_members IS NOT NULL AND min_members=1 AND max_members=1) OR
      (entry_mode='TEAM' AND min_members IS NOT NULL AND max_members IS NOT NULL AND min_members>=1 AND max_members>=min_members AND max_members<=100)),
    CONSTRAINT ck_competition_location CHECK (location_mode IN ('UNKNOWN','ONLINE','OFFLINE','HYBRID')),
    CONSTRAINT ck_competition_registration_dates CHECK (
      registration_opens_at IS NULL OR registration_closes_at IS NULL OR registration_opens_at<registration_closes_at),
    CONSTRAINT ck_competition_event_dates CHECK (starts_at IS NULL OR ends_at IS NULL OR starts_at<ends_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE competition_links (
    id BIGINT NOT NULL AUTO_INCREMENT,
    revision_id BIGINT NOT NULL,
    link_type VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    url VARCHAR(2048) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    target_host VARCHAR(253) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_competition_revision_link (revision_id,link_type),
    CONSTRAINT fk_competition_link_revision FOREIGN KEY (revision_id) REFERENCES competition_revisions(id),
    CONSTRAINT ck_competition_link_type CHECK (link_type IN ('ANNOUNCEMENT','REGISTRATION'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
