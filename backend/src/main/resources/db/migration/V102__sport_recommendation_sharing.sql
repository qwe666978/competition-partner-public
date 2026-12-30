-- Separate, explicit outward summary grants. Existing self-only permissions never create rows here.
CREATE TABLE user_recommendation_sharing (
 user_id BIGINT NOT NULL PRIMARY KEY,
 version BIGINT NOT NULL,
 share_project BOOLEAN NOT NULL DEFAULT FALSE,
 share_position BOOLEAN NOT NULL DEFAULT FALSE,
 share_level BOOLEAN NOT NULL DEFAULT FALSE,
 share_time BOOLEAN NOT NULL DEFAULT FALSE,
 share_venue BOOLEAN NOT NULL DEFAULT FALSE,
 project_use_version BIGINT NOT NULL DEFAULT 0,
 position_use_version BIGINT NOT NULL DEFAULT 0,
 level_use_version BIGINT NOT NULL DEFAULT 0,
 time_use_version BIGINT NOT NULL DEFAULT 0,
 venue_use_version BIGINT NOT NULL DEFAULT 0,
 updated_at DATETIME(6) NOT NULL,
 CONSTRAINT fk_recommendation_sharing_user FOREIGN KEY(user_id) REFERENCES users(id),
 CONSTRAINT ck_recommendation_sharing_version CHECK(version>=1),
 CONSTRAINT ck_recommendation_sharing_binding CHECK(
  project_use_version>=0 AND position_use_version>=0 AND level_use_version>=0 AND time_use_version>=0 AND venue_use_version>=0
  AND (share_project=FALSE OR project_use_version>0)
  AND (share_position=FALSE OR position_use_version>0)
  AND (share_level=FALSE OR level_use_version>0)
  AND (share_time=FALSE OR time_use_version>0)
  AND (share_venue=FALSE OR venue_use_version>0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
