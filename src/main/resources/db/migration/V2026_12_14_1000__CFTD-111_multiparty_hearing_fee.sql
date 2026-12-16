ALTER TABLE multiparty.claim ADD COLUMN hearing_fee_due_on DATE;
ALTER TABLE multiparty.claim ADD COLUMN hearing_fee_paid BOOLEAN NOT NULL DEFAULT FALSE;
