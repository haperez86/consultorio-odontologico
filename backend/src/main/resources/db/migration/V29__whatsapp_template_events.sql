-- V29 — WhatsApp phase 2.2: template category and quality events (docs/integraciones/WHATSAPP_FASE2_2_HARDENING.md).
--
-- Meta notifies three independent kinds of template event: status (approved, paused...), category (a template can be
-- recategorised, which changes its price and rules) and quality. Each one keeps the time Meta gave the event, so an old
-- notification that arrives late (webhooks are not ordered) never overwrites a newer one. Additive only: no existing
-- column or row changes, and no sending setting is touched.

ALTER TABLE message_template ADD COLUMN quality_score varchar(10)
    CHECK (quality_score IN ('GREEN', 'YELLOW', 'RED', 'UNKNOWN'));
ALTER TABLE message_template ADD COLUMN status_event_at timestamptz;
ALTER TABLE message_template ADD COLUMN category_event_at timestamptz;
ALTER TABLE message_template ADD COLUMN quality_event_at timestamptz;

GRANT UPDATE (category, quality_score, status_event_at, category_event_at, quality_event_at) ON message_template TO ${app_role};

-- ROLLBACK (manual). One statement per line:
--   REVOKE UPDATE (category, quality_score, status_event_at, category_event_at, quality_event_at) ON message_template FROM ${app_role};
--   ALTER TABLE message_template DROP COLUMN quality_event_at;
--   ALTER TABLE message_template DROP COLUMN category_event_at;
--   ALTER TABLE message_template DROP COLUMN status_event_at;
--   ALTER TABLE message_template DROP COLUMN quality_score;
--   DELETE FROM flyway_schema_history WHERE version = '29';
