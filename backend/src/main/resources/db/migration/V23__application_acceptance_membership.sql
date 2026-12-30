ALTER TABLE team_memberships DROP CHECK team_memberships_chk_1,
 ADD CONSTRAINT ck_membership_role CHECK(role_snapshot IN ('CAPTAIN','MEMBER'));
ALTER TABLE team_events DROP CHECK team_events_chk_1, DROP CHECK team_events_chk_2,
 ADD CONSTRAINT ck_team_event_action CHECK(action IN ('CREATED','DISSOLVED','JOINED') AND version>=1),
 ADD CONSTRAINT ck_team_event_reason CHECK((action='CREATED' AND reason IS NULL) OR
 (action IN ('DISSOLVED','JOINED') AND reason IS NOT NULL AND CHAR_LENGTH(TRIM(reason))>0));
ALTER TABLE team_requests ADD accepted_membership_id BIGINT NULL,
 ADD CONSTRAINT fk_accepted_membership FOREIGN KEY(accepted_membership_id,scope_id,applicant_id,team_id)
 REFERENCES team_memberships(id,scope_id,user_id,team_id),
 DROP CHECK ck_team_request_state,
 ADD CONSTRAINT ck_team_request_state_v23 CHECK(
 (state='PENDING' AND version=1 AND closed_at IS NULL AND closed_by IS NULL AND close_reason IS NULL AND accepted_membership_id IS NULL) OR
 (state IN ('WITHDRAWN','REJECTED','ACCEPTED','INVALIDATED') AND version=2 AND closed_at IS NOT NULL AND closed_at>=created_at
 AND closed_by IS NOT NULL AND close_reason IS NOT NULL AND CHAR_LENGTH(TRIM(close_reason))>0
 AND ((state='WITHDRAWN' AND closed_by=applicant_id) OR (state IN ('REJECTED','ACCEPTED','INVALIDATED') AND closed_by<>applicant_id))
 AND ((state='ACCEPTED' AND accepted_membership_id IS NOT NULL) OR (state<>'ACCEPTED' AND accepted_membership_id IS NULL))));
ALTER TABLE team_request_events DROP CHECK ck_team_request_event,
 ADD CONSTRAINT ck_team_request_event_v23 CHECK((action='SUBMITTED' AND version=1 AND reason IS NULL) OR
 (action IN ('WITHDRAWN','REJECTED','ACCEPTED','INVALIDATED') AND version=2 AND reason IS NOT NULL AND CHAR_LENGTH(TRIM(reason))>0));
