-- The approved snapshot remains public while its private working draft is edited.
ALTER TABLE teams ADD recruitment_edit_base_id BIGINT NULL,
 ADD CONSTRAINT fk_team_edit_base FOREIGN KEY(recruitment_edit_base_id,id)
 REFERENCES team_recruitment_submissions(id,team_id);
