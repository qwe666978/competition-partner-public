ALTER TABLE team_requests DROP CHECK team_requests_chk_3,
 ADD CONSTRAINT ck_team_request_state CHECK(
 (state='PENDING' AND version=1 AND closed_at IS NULL AND closed_by IS NULL AND close_reason IS NULL) OR
 (state IN ('WITHDRAWN','REJECTED') AND version=2 AND closed_at IS NOT NULL AND closed_at>=created_at
  AND closed_by IS NOT NULL AND close_reason IS NOT NULL AND CHAR_LENGTH(TRIM(close_reason))>0
  AND ((state='WITHDRAWN' AND closed_by=applicant_id) OR (state='REJECTED' AND closed_by<>applicant_id))));
ALTER TABLE team_request_events DROP CHECK team_request_events_chk_1,
 ADD CONSTRAINT ck_team_request_event CHECK(
 (action='SUBMITTED' AND version=1 AND reason IS NULL) OR
 (action IN ('WITHDRAWN','REJECTED') AND version=2 AND reason IS NOT NULL AND CHAR_LENGTH(TRIM(reason))>0));
