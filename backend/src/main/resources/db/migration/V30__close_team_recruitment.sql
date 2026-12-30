-- Recruitment permission is independent of team lifecycle and approval snapshots.
ALTER TABLE teams
 ADD recruitment_status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'OPEN',
 ADD CONSTRAINT ck_team_recruitment_status CHECK(recruitment_status IN ('OPEN','CLOSED'));
UPDATE teams SET recruitment_status='CLOSED' WHERE lifecycle='DISSOLVED';

ALTER TABLE team_events DROP CHECK ck_team_event_action_v27, DROP CHECK ck_team_event_reason_v27,
 ADD CONSTRAINT ck_team_event_action_v30 CHECK(action IN ('CREATED','DISSOLVED','JOINED','EXITED','REMOVED','CAPTAIN_CHANGED','RECRUIT_CLOSED') AND version>=1),
 ADD CONSTRAINT ck_team_event_reason_v30 CHECK((action='CREATED' AND reason IS NULL) OR
 (action IN ('DISSOLVED','JOINED','EXITED','REMOVED','CAPTAIN_CHANGED','RECRUIT_CLOSED') AND reason IS NOT NULL AND CHAR_LENGTH(TRIM(reason))>0));
