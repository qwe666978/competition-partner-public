ALTER TABLE competition_revisions
    ADD COLUMN event_progress VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'UNREPORTED',
    ADD CONSTRAINT ck_event_progress CHECK (event_progress IN ('UNREPORTED','SCHEDULED','ONGOING','ENDED','CANCELLED'));
