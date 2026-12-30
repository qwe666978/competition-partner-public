-- Keep the existing discoverable value; never enable old accounts by migration.
ALTER TABLE user_profiles
 ADD COLUMN discovery_version BIGINT NOT NULL DEFAULT 0,
 ADD COLUMN discovery_updated_at DATETIME(6) NULL,
 ADD CONSTRAINT ck_profiles_discovery_version CHECK(discovery_version>=0),
 ADD CONSTRAINT ck_profiles_discoverable_boolean CHECK(discoverable IN (0,1));

CREATE TABLE user_discovery_events (
 user_id BIGINT NOT NULL,
 version BIGINT NOT NULL,
 enabled BOOLEAN NOT NULL,
 created_at DATETIME(6) NOT NULL,
 PRIMARY KEY(user_id,version),
 CONSTRAINT fk_discovery_events_user FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE,
 CONSTRAINT ck_discovery_event_version CHECK(version>=1),
 CONSTRAINT ck_discovery_event_enabled CHECK(enabled IN (0,1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
