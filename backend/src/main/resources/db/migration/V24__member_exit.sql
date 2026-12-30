ALTER TABLE team_memberships ADD end_action VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL;
UPDATE team_memberships SET end_action='ENDED' WHERE left_at IS NOT NULL;
ALTER TABLE team_memberships ADD CONSTRAINT ck_membership_end_action CHECK(
 (left_at IS NULL AND end_action IS NULL) OR
 (left_at IS NOT NULL AND end_action IS NOT NULL AND end_action IN ('EXITED','ENDED')));

ALTER TABLE team_events DROP CHECK ck_team_event_action, DROP CHECK ck_team_event_reason,
 ADD CONSTRAINT ck_team_event_action_v24 CHECK(action IN ('CREATED','DISSOLVED','JOINED','EXITED') AND version>=1),
 ADD CONSTRAINT ck_team_event_reason_v24 CHECK((action='CREATED' AND reason IS NULL) OR
 (action IN ('DISSOLVED','JOINED','EXITED') AND reason IS NOT NULL AND CHAR_LENGTH(TRIM(reason))>0));
