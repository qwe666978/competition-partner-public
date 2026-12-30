ALTER TABLE competition_revisions
    ADD COLUMN registration_suspension VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'UNREPORTED',
    ADD CONSTRAINT ck_registration_suspension CHECK (registration_suspension IN ('UNREPORTED','SUSPENDED'));
