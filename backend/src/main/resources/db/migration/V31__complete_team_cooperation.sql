-- Completion records the captain's station-side decision, not organizer certification.
ALTER TABLE teams DROP CHECK teams_chk_2,
 ADD CONSTRAINT ck_team_lifecycle_v31 CHECK(
 (lifecycle='ACTIVE' AND ended_at IS NULL AND end_reason IS NULL) OR
 (lifecycle IN ('DISSOLVED','COMPLETED') AND ended_at IS NOT NULL AND end_reason IS NOT NULL AND CHAR_LENGTH(TRIM(end_reason))>0));
ALTER TABLE team_events DROP CHECK ck_team_event_action_v30, DROP CHECK ck_team_event_reason_v30,
 ADD CONSTRAINT ck_team_event_action_v31 CHECK(action IN ('CREATED','DISSOLVED','COMPLETED','JOINED','EXITED','REMOVED','CAPTAIN_CHANGED','RECRUIT_CLOSED') AND version>=1),
 ADD CONSTRAINT ck_team_event_reason_v31 CHECK((action='CREATED' AND reason IS NULL) OR
 (action IN ('DISSOLVED','COMPLETED','JOINED','EXITED','REMOVED','CAPTAIN_CHANGED','RECRUIT_CLOSED') AND reason IS NOT NULL AND CHAR_LENGTH(TRIM(reason))>0));
