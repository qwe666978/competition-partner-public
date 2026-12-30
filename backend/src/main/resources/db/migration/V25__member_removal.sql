ALTER TABLE team_memberships
 ADD removed_by BIGINT NULL,
 ADD CONSTRAINT fk_membership_removed_by FOREIGN KEY(removed_by) REFERENCES users(id),
 DROP CHECK ck_membership_end_action,
 ADD CONSTRAINT ck_membership_end_action_v25 CHECK(
  (left_at IS NULL AND end_action IS NULL) OR
  (left_at IS NOT NULL AND end_action IS NOT NULL AND end_action IN ('EXITED','ENDED','REMOVED'))),
 ADD CONSTRAINT ck_membership_remover CHECK(
  (end_action='REMOVED' AND removed_by IS NOT NULL AND removed_by<>user_id) OR
  ((end_action IS NULL OR end_action<>'REMOVED') AND removed_by IS NULL));
ALTER TABLE team_events DROP CHECK ck_team_event_action_v24, DROP CHECK ck_team_event_reason_v24,
 ADD CONSTRAINT ck_team_event_action_v25 CHECK(action IN ('CREATED','DISSOLVED','JOINED','EXITED','REMOVED') AND version>=1),
 ADD CONSTRAINT ck_team_event_reason_v25 CHECK((action='CREATED' AND reason IS NULL) OR
  (action IN ('DISSOLVED','JOINED','EXITED','REMOVED') AND reason IS NOT NULL AND CHAR_LENGTH(TRIM(reason))>0));
