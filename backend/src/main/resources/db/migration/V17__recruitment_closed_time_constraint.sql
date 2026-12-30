-- MySQL CHECK accepts UNKNOWN; explicitly reject a missing terminal timestamp.
ALTER TABLE team_recruitment_submissions
 ADD CONSTRAINT ck_recruitment_closed_time CHECK(state='PENDING' OR closed_at IS NOT NULL);
