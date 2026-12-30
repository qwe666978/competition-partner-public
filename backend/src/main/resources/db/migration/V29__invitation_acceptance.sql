ALTER TABLE team_requests DROP CHECK ck_team_request_state_v28,
 ADD CONSTRAINT ck_team_request_state_v29 CHECK(
 (state='PENDING' AND version=1 AND closed_at IS NULL AND closed_by IS NULL AND close_reason IS NULL AND accepted_membership_id IS NULL) OR
 (version=2 AND closed_at IS NOT NULL AND closed_at>=created_at AND closed_by IS NOT NULL
 AND close_reason IS NOT NULL AND CHAR_LENGTH(TRIM(close_reason))>0
 AND ((request_type='APPLY' AND ((state='WITHDRAWN' AND closed_by=applicant_id) OR
   (state IN ('REJECTED','ACCEPTED') AND closed_by<>applicant_id) OR state='INVALIDATED')) OR
 (request_type='INVITE' AND ((state='WITHDRAWN' AND closed_by<>applicant_id) OR
   (state IN ('REJECTED','ACCEPTED') AND closed_by=applicant_id) OR state='INVALIDATED')))
 AND ((state='ACCEPTED' AND accepted_membership_id IS NOT NULL) OR (state<>'ACCEPTED' AND accepted_membership_id IS NULL))));
