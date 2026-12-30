ALTER TABLE notifications
 DROP CHECK ck_notification_context,
 ADD review_appeal_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
 ADD UNIQUE KEY uq_notification_review_appeal(recipient_id,review_appeal_id),
 ADD CONSTRAINT fk_notification_review_appeal_decision FOREIGN KEY(review_appeal_id)
   REFERENCES review_appeal_decisions(appeal_id),
 ADD CONSTRAINT ck_notification_context CHECK(
   (review_appeal_id IS NULL AND evidence_review_id IS NULL AND lead_id IS NULL AND scope_id IS NOT NULL AND revision_id IS NOT NULL)
   OR (review_appeal_id IS NULL AND evidence_review_id IS NULL AND lead_id IS NOT NULL AND scope_id IS NULL AND revision_id IS NULL)
   OR (review_appeal_id IS NULL AND evidence_review_id IS NOT NULL AND lead_id IS NULL AND scope_id IS NULL AND revision_id IS NULL)
   OR (review_appeal_id IS NOT NULL AND evidence_review_id IS NULL AND lead_id IS NULL AND scope_id IS NULL AND revision_id IS NULL)),
 ADD CONSTRAINT ck_notification_review_appeal_kind CHECK(
   (review_appeal_id IS NOT NULL AND kind='REVIEW_APPEAL_DECIDED')
   OR (review_appeal_id IS NULL AND kind<>'REVIEW_APPEAL_DECIDED'));
