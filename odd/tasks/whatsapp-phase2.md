# WhatsApp phase 2 — Meta Cloud API (real provider, sending OFF)
Branch: feat/documents-professional-link (no commits made). Delivery: local only. Test runner: `./mvnw test`, `ng test`.

## Specs
S1 Real Meta adapter (template send, error classification, timeouts, correlation). S2 Secrets only from the environment; simulated + `WHATSAPP_ENABLED=false` stay default; selecting Meta never enables sending. S3 Webhook GET verify + POST with HMAC SHA-256 over the raw body; duplicates/out-of-order safe. S4 Status sync sent/delivered/read/failed. S5 Only Meta-approved templates. S6 Consent revalidated; BAJA/STOP. S7 `/whatsapp` shows the separated states. S8 Tests without real credentials. S9 `docs/integraciones/WHATSAPP_FASE2_META_CLOUD_API.md`.

## Tasks
T1 provider+client+classifier (S1,S2) inline — done. T2 webhook+status+opt-out (S3-S6) inline — done. T3 service/controller/readiness (S2,S7) inline — done. T4 tests (S8) inline — done. T5 frontend (S7) inline — done. T6 docs (S9) inline — done. Route: all inline, no writer trigger.

## Log
L1 (2026-12-17): user request "WHATSAPP FASE 2 — INTEGRACIÓN REAL CON META CLOUD API" (see conversation). Migration V28 justified: opt-out rows have no app user; Meta owns template approval.

## Phase 2.1 — Meta preparation (read-only review, 2026-12-17, no code changed)
Deliverable: `docs/integraciones/WHATSAPP_FASE2_1_PREPARACION_META.md`.

Confirmed from official Meta docs: template send shape (positional body params); status webhook values and `errors[]`; `biz_opaque_callback_data` returned in status webhooks only if sent; `message_template_status_update` payload (WABA id at `entry[].id`, `event`, `message_template_name`, `message_template_language`, `reason`); separate `template_category_update` and `message_template_quality_update`; HMAC `X-Hub-Signature-256`; retries up to 7 days, duplicates/out-of-order possible, 3 MB cap, valid TLS required; `subscribed_apps` call; three token permissions; per-message pricing since 2025-07-01.
Not confirmed (validate in first controlled test): placement/length/template support of `biz_opaque_callback_data` on send; `GET /{phone-number-id}` fields and `GET /{waba}/message_templates` paging; Colombia numeric rates (downloadable files unreadable); Utility category for appointment notices; quick-reply buttons on Utility templates; latest Graph version (v26.0 vs v27.0 conflict).
Decisions: keep Graph `v24.0` (supported until 2028-02-18), plan upgrade separately; use a NEW dedicated number (no direct coexistence; existing WhatsApp numbers must be deleted first, never without clinic authorization); template bodies stay as seeded in V27 (changing them needs a code/migration change).
Pending code adjustments (not done): A1 normalize `-`/`_` language in template webhook; A2 switch to disable `biz_opaque_callback_data` (before first send); A3 handle `template_category_update`/quality; A4 map ARCHIVED/LOCKED/FLAGGED/LIMIT_EXCEEDED; A5 paginate template list; A6 quick-reply buttons (clinic decision); A7 `from_user_id` users; A8 fix Phase 2 doc (3 permissions, subscribed_apps); A9 Graph upgrade plan.
Pending clinic decisions: template texts, opt-out keywords, who reads inbound replies, new number vs BSP, reminder lead times.
