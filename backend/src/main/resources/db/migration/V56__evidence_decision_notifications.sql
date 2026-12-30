ALTER TABLE evidence_review_requests ADD UNIQUE KEY uq_evidence_review_owner(id,owner_id);

ALTER TABLE notifications
 DROP CHECK ck_notification_context,
 ADD evidence_review_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
 ADD UNIQUE KEY uq_notification_evidence_decision(evidence_review_id),
 ADD CONSTRAINT fk_notification_evidence_owner FOREIGN KEY(evidence_review_id,recipient_id)
   REFERENCES evidence_review_requests(id,owner_id),
 ADD CONSTRAINT fk_notification_evidence_decision FOREIGN KEY(evidence_review_id)
   REFERENCES evidence_review_decisions(request_id),
 ADD CONSTRAINT ck_notification_context CHECK(
   (evidence_review_id IS NULL AND lead_id IS NULL AND scope_id IS NOT NULL AND revision_id IS NOT NULL)
   OR (evidence_review_id IS NULL AND lead_id IS NOT NULL AND scope_id IS NULL AND revision_id IS NULL)
   OR (evidence_review_id IS NOT NULL AND lead_id IS NULL AND scope_id IS NULL AND revision_id IS NULL)),
 ADD CONSTRAINT ck_notification_evidence_kind CHECK(
   (evidence_review_id IS NOT NULL AND kind='EVIDENCE_REVIEW_DECIDED')
   OR (evidence_review_id IS NULL AND kind<>'EVIDENCE_REVIEW_DECIDED'));
