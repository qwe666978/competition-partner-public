CREATE TABLE users (
    id BIGINT NOT NULL AUTO_INCREMENT,
    email_normalized VARCHAR(254) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    password_hash VARCHAR(100) CHARACTER SET ascii NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    age_band VARCHAR(16) NOT NULL,
    email_verified_at TIMESTAMP(6) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uq_users_email (email_normalized),
    CONSTRAINT ck_users_status CHECK (status IN ('ACTIVE','DISABLED','CLOSING')),
    CONSTRAINT ck_users_age CHECK (age_band IN ('ADULT','TEEN'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE user_profiles (
    user_id BIGINT NOT NULL,
    nickname VARCHAR(40) NOT NULL,
    school VARCHAR(100) NULL,
    major VARCHAR(100) NULL,
    city_code VARCHAR(30) NULL,
    bio VARCHAR(500) NULL,
    background VARCHAR(200) NULL,
    visibility VARCHAR(16) NOT NULL DEFAULT 'PRIVATE',
    discoverable BOOLEAN NOT NULL DEFAULT FALSE,
    version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (user_id),
    CONSTRAINT fk_profiles_user FOREIGN KEY (user_id) REFERENCES users(id),
    CONSTRAINT ck_profiles_visibility CHECK (visibility IN ('PRIVATE','PUBLIC')),
    CONSTRAINT ck_profiles_version CHECK (version >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE user_roles (
    user_id BIGINT NOT NULL,
    role VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (user_id, role),
    CONSTRAINT fk_roles_user FOREIGN KEY (user_id) REFERENCES users(id),
    CONSTRAINT ck_roles_name CHECK (role IN ('USER','MODERATOR','ADMIN'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
