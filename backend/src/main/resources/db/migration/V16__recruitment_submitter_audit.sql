-- V15 has already run in isolated tests; preserve its checksum.
-- Captain transfer does not exist in the V15 application, so the current captain
-- is the original submitter for every existing row created by that version.
ALTER TABLE team_recruitment_submissions ADD submitted_by BIGINT NULL;
UPDATE team_recruitment_submissions s JOIN teams t ON t.id=s.team_id SET s.submitted_by=t.captain_id WHERE s.submitted_by IS NULL;
ALTER TABLE team_recruitment_submissions MODIFY submitted_by BIGINT NOT NULL,
 ADD CONSTRAINT fk_recruitment_submitter FOREIGN KEY(submitted_by) REFERENCES users(id);
