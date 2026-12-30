CREATE TABLE competition_favorites (
    user_id BIGINT NOT NULL,
    scope_id BIGINT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (user_id,scope_id),
    KEY ix_favorite_user_time (user_id,created_at,scope_id),
    CONSTRAINT fk_favorite_user FOREIGN KEY (user_id) REFERENCES users(id),
    CONSTRAINT fk_favorite_scope FOREIGN KEY (scope_id) REFERENCES competition_scopes(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE competition_scopes
    ADD KEY ix_scope_publication (publication_status,approved_revision_id,id);

ALTER TABLE competition_revisions
    ADD KEY ix_revision_discovery (category_code,registration_closes_at,id);
