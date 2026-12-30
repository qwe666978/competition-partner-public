-- An invitation preference is independent of public profile/resume visibility.
ALTER TABLE user_profiles
 ADD team_invitations_enabled BOOLEAN NOT NULL DEFAULT FALSE,
 ADD invitation_settings_version BIGINT NOT NULL DEFAULT 0,
 ADD CONSTRAINT ck_invitation_settings_version CHECK(invitation_settings_version>=0);

-- applicant_id is the candidate in both directions; recipient_id preserves the original captain.
-- Both kinds share pending_team_requests(team_id,applicant_id), so no second pending direction exists.
ALTER TABLE team_requests DROP CHECK team_requests_chk_1,
 ADD CONSTRAINT ck_team_request_type_v28 CHECK(request_type IN ('APPLY','INVITE') AND applicant_id<>recipient_id AND eligibility_acknowledged=TRUE),
 DROP CHECK ck_team_request_state_v23,
 ADD CONSTRAINT ck_team_request_state_v28 CHECK(
 (state='PENDING' AND version=1 AND closed_at IS NULL AND closed_by IS NULL AND close_reason IS NULL AND accepted_membership_id IS NULL) OR
 (version=2 AND closed_at IS NOT NULL AND closed_at>=created_at AND closed_by IS NOT NULL
 AND close_reason IS NOT NULL AND CHAR_LENGTH(TRIM(close_reason))>0 AND
 ((request_type='APPLY' AND state IN ('WITHDRAWN','REJECTED','ACCEPTED','INVALIDATED')
   AND ((state='WITHDRAWN' AND closed_by=applicant_id) OR (state IN ('REJECTED','ACCEPTED','INVALIDATED') AND closed_by<>applicant_id))) OR
  (request_type='INVITE' AND ((state='WITHDRAWN' AND closed_by<>applicant_id) OR (state='REJECTED' AND closed_by=applicant_id) OR state='INVALIDATED')))
 AND ((state='ACCEPTED' AND accepted_membership_id IS NOT NULL) OR (state<>'ACCEPTED' AND accepted_membership_id IS NULL))));
ALTER TABLE team_request_events DROP CHECK ck_team_request_event_v23,
 ADD CONSTRAINT ck_team_request_event_v28 CHECK((action IN ('SUBMITTED','INVITED') AND version=1 AND reason IS NULL) OR
 (action IN ('WITHDRAWN','REJECTED','ACCEPTED','INVALIDATED') AND version=2 AND reason IS NOT NULL AND CHAR_LENGTH(TRIM(reason))>0));
