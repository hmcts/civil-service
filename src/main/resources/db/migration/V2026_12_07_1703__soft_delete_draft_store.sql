-- Soft-delete keeps the draft row for audit. Resume and load ignore deleted_at.
-- Rows stay until the expired-draft purge, which hard-deletes once expires_at has passed.
-- Unique indexes cover only drafts that have not been deleted, so a user can start another one.

ALTER TABLE dbs.draft_store
  ADD COLUMN deleted_at TIMESTAMP;

DROP INDEX IF EXISTS dbs.uq_draft_store_active_draft;
CREATE UNIQUE INDEX uq_draft_store_active_draft
  ON dbs.draft_store (user_id)
  WHERE draft_type = 'DRAFT_CLAIM'
    AND case_id IS NULL
    AND deleted_at IS NULL;

DROP INDEX IF EXISTS dbs.uq_draft_store_user_case;
CREATE UNIQUE INDEX uq_draft_store_user_case
  ON dbs.draft_store (user_id, case_id)
  WHERE draft_type = 'DRAFT_CLAIM'
    AND case_id IS NOT NULL
    AND deleted_at IS NULL;

DROP INDEX IF EXISTS dbs.uq_draft_store_submission_id;
CREATE UNIQUE INDEX uq_draft_store_submission_id
  ON dbs.draft_store (submission_id)
  WHERE submission_id IS NOT NULL
    AND deleted_at IS NULL;
