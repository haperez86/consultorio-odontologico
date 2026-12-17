-- V28 — WhatsApp Meta Cloud API integration, phase 2 (docs/integraciones/WHATSAPP_FASE2_META_CLOUD_API.md).
--
-- Two demonstrated needs, nothing else:
--  1. A patient can withdraw consent by replying BAJA/STOP on WhatsApp. That row has no application user behind it, so
--     communication_preference.recorded_by must accept NULL (only for source WHATSAPP; every other source still needs a user).
--  2. Meta decides when a template is approved, rejected or paused (webhook / manual sync), so the application role needs
--     UPDATE on the status columns of message_template, plus the moment it was last synchronised.
-- Real sending stays OFF: no setting is changed here.

ALTER TABLE communication_preference ALTER COLUMN recorded_by DROP NOT NULL;
ALTER TABLE communication_preference ADD CONSTRAINT communication_preference_recorded_by_chk
    CHECK (recorded_by IS NOT NULL OR source = 'WHATSAPP');

ALTER TABLE message_template ADD COLUMN status_synced_at timestamptz;
ALTER TABLE message_template ADD COLUMN status_reason varchar(300);
GRANT UPDATE (approval_status, status_synced_at, status_reason, updated_at) ON message_template TO ${app_role};

-- ROLLBACK (manual; only while no preference was recorded without a user). One statement per line:
--   REVOKE UPDATE ON message_template FROM ${app_role};
--   ALTER TABLE message_template DROP COLUMN status_reason;
--   ALTER TABLE message_template DROP COLUMN status_synced_at;
--   ALTER TABLE communication_preference DROP CONSTRAINT communication_preference_recorded_by_chk;
--   ALTER TABLE communication_preference ALTER COLUMN recorded_by SET NOT NULL;
--   DELETE FROM flyway_schema_history WHERE version = '28';
