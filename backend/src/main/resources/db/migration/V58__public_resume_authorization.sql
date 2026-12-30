-- Never infer real publication from the existing private PREPARED settings.
ALTER TABLE users ADD COLUMN resume_eligibility_version BIGINT NOT NULL DEFAULT 0,
 ADD CONSTRAINT ck_resume_eligibility_version CHECK (resume_eligibility_version BETWEEN 0 AND 9007199254740991);

-- Preserve revocation even if status/age changes twice between HTTP requests.
-- A single SET avoids delimiter-dependent stored-program parsing.
CREATE TRIGGER users_resume_eligibility_before_update BEFORE UPDATE ON users
FOR EACH ROW SET NEW.resume_eligibility_version = OLD.resume_eligibility_version
 + IF(NEW.status <> OLD.status OR NEW.age_band <> OLD.age_band, 1, 0);

CREATE TABLE public_resume_profiles (
 owner_id BIGINT PRIMARY KEY,
 public_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
 public_name VARCHAR(40) NOT NULL,
 version BIGINT NOT NULL, generation BIGINT NOT NULL, eligibility_version BIGINT NOT NULL,
 enabled BOOLEAN NOT NULL, recorded_at DATETIME(6) NOT NULL,
 FOREIGN KEY(owner_id) REFERENCES users(id),
 CHECK(version BETWEEN 1 AND 9007199254740991),
 CHECK(generation BETWEEN 1 AND 9007199254740991),
 CHECK(eligibility_version BETWEEN 0 AND 9007199254740991),
 CHECK(enabled IN (0,1)), CHECK(enabled=0 OR CHAR_LENGTH(TRIM(public_name)) BETWEEN 1 AND 40)
) ENGINE=InnoDB;

CREATE TABLE public_resume_profile_commands (
 owner_id BIGINT NOT NULL, request_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 public_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL, public_name VARCHAR(40) NOT NULL,
 result_version BIGINT NOT NULL, generation BIGINT NOT NULL, eligibility_version BIGINT NOT NULL,
 enabled BOOLEAN NOT NULL, consent_accepted BOOLEAN NOT NULL,
 policy_version VARCHAR(32) NOT NULL, recorded_at DATETIME(6) NOT NULL,
 PRIMARY KEY(owner_id,request_key), FOREIGN KEY(owner_id) REFERENCES public_resume_profiles(owner_id),
 CHECK(result_version BETWEEN 1 AND 9007199254740991), CHECK(generation BETWEEN 1 AND 9007199254740991),
 CHECK(eligibility_version BETWEEN 0 AND 9007199254740991),
 CHECK(enabled IN (0,1)), CHECK(consent_accepted IN (0,1)), CHECK(enabled=0 OR consent_accepted=1),
 CHECK(policy_version='PUBLIC_RESUME_V1')
) ENGINE=InnoDB;

CREATE TABLE public_resume_entries (
 experience_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY, owner_id BIGINT NOT NULL,
 version BIGINT NOT NULL, profile_generation BIGINT NOT NULL, eligibility_version BIGINT NOT NULL,
 revision_no BIGINT NOT NULL, settings_version BIGINT NOT NULL, field_mask INT NOT NULL,
 enabled BOOLEAN NOT NULL, recorded_at DATETIME(6) NOT NULL,
 FOREIGN KEY(experience_id,owner_id) REFERENCES experiences(id,owner_id),
 FOREIGN KEY(owner_id) REFERENCES public_resume_profiles(owner_id),
 FOREIGN KEY(experience_id,revision_no) REFERENCES experience_revisions(experience_id,revision_no),
 FOREIGN KEY(experience_id) REFERENCES experience_publication_settings(experience_id),
 INDEX ix_public_resume_owner(owner_id,enabled,recorded_at,experience_id),
 CHECK(version BETWEEN 1 AND 9007199254740991), CHECK(profile_generation BETWEEN 1 AND 9007199254740991),
 CHECK(eligibility_version BETWEEN 0 AND 9007199254740991), CHECK(settings_version BETWEEN 1 AND 9007199254740991),
 CHECK(field_mask BETWEEN 0 AND 31), CHECK(enabled IN (0,1))
) ENGINE=InnoDB;

CREATE TABLE public_resume_entry_commands (
 experience_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 result_version BIGINT NOT NULL, profile_generation BIGINT NOT NULL, eligibility_version BIGINT NOT NULL,
 revision_no BIGINT NOT NULL, settings_version BIGINT NOT NULL, field_mask INT NOT NULL,
 enabled BOOLEAN NOT NULL, consent_accepted BOOLEAN NOT NULL, policy_version VARCHAR(32) NOT NULL,
 recorded_at DATETIME(6) NOT NULL,
 PRIMARY KEY(experience_id,request_key),
 FOREIGN KEY(experience_id) REFERENCES public_resume_entries(experience_id),
 FOREIGN KEY(experience_id,revision_no) REFERENCES experience_revisions(experience_id,revision_no),
 CHECK(result_version BETWEEN 1 AND 9007199254740991), CHECK(profile_generation BETWEEN 1 AND 9007199254740991),
 CHECK(eligibility_version BETWEEN 0 AND 9007199254740991), CHECK(settings_version BETWEEN 1 AND 9007199254740991),
 CHECK(field_mask BETWEEN 0 AND 31), CHECK(enabled IN (0,1)), CHECK(consent_accepted IN (0,1)),
 CHECK(enabled=0 OR consent_accepted=1), CHECK(policy_version='PUBLIC_RESUME_V1')
) ENGINE=InnoDB;
