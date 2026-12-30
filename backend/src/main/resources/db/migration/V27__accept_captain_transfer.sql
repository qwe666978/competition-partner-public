ALTER TABLE captain_transfers ADD accepted_team_version BIGINT NULL,
 DROP CHECK captain_transfers_chk_3,
 ADD CONSTRAINT ck_transfer_state_v27 CHECK(
 (state='PENDING' AND version=1 AND closed_at IS NULL AND closed_by IS NULL AND close_reason IS NULL) OR
 (state IN ('WITHDRAWN','REJECTED','EXPIRED','INVALIDATED','ACCEPTED') AND version=2 AND closed_at IS NOT NULL AND closed_at>=created_at
 AND closed_by IS NOT NULL AND close_reason IS NOT NULL AND CHAR_LENGTH(TRIM(close_reason))>0
 AND ((state='WITHDRAWN' AND closed_by=from_user_id) OR (state IN ('REJECTED','ACCEPTED') AND closed_by=to_user_id) OR state IN ('EXPIRED','INVALIDATED')))),
 ADD CONSTRAINT ck_transfer_accepted_version CHECK(
 (state='ACCEPTED' AND accepted_team_version IS NOT NULL AND accepted_team_version>team_version) OR
 (state<>'ACCEPTED' AND accepted_team_version IS NULL));
ALTER TABLE captain_transfer_events DROP CHECK captain_transfer_events_chk_1,
 ADD CONSTRAINT ck_transfer_event_v27 CHECK((version=1 AND action='CREATED' AND reason IS NULL) OR
 (version=2 AND action IN ('WITHDRAWN','REJECTED','EXPIRED','INVALIDATED','ACCEPTED') AND reason IS NOT NULL AND CHAR_LENGTH(TRIM(reason))>0));
ALTER TABLE team_events DROP CHECK ck_team_event_action_v25,DROP CHECK ck_team_event_reason_v25,
 ADD CONSTRAINT ck_team_event_action_v27 CHECK(action IN ('CREATED','DISSOLVED','JOINED','EXITED','REMOVED','CAPTAIN_CHANGED') AND version>=1),
 ADD CONSTRAINT ck_team_event_reason_v27 CHECK((action='CREATED' AND reason IS NULL) OR
 (action IN ('DISSOLVED','JOINED','EXITED','REMOVED','CAPTAIN_CHANGED') AND reason IS NOT NULL AND CHAR_LENGTH(TRIM(reason))>0));
