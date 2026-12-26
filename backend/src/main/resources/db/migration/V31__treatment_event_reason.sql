-- D-M08-01: keep the reason given when a treatment plan or item is cancelled. It stays optional, so earlier
-- events and every other event type leave it NULL. treatment_event remains append-only (V12).
ALTER TABLE treatment_event ADD COLUMN reason varchar(300);
