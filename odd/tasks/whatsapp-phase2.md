# WhatsApp phase 2 — Meta Cloud API (real provider, sending OFF)
Branch: feat/documents-professional-link (no commits made). Delivery: local only. Test runner: `./mvnw test`, `ng test`.

## Specs
S1 Real Meta adapter (template send, error classification, timeouts, correlation). S2 Secrets only from the environment; simulated + `WHATSAPP_ENABLED=false` stay default; selecting Meta never enables sending. S3 Webhook GET verify + POST with HMAC SHA-256 over the raw body; duplicates/out-of-order safe. S4 Status sync sent/delivered/read/failed. S5 Only Meta-approved templates. S6 Consent revalidated; BAJA/STOP. S7 `/whatsapp` shows the separated states. S8 Tests without real credentials. S9 `docs/integraciones/WHATSAPP_FASE2_META_CLOUD_API.md`.

## Tasks
T1 provider+client+classifier (S1,S2) inline — done. T2 webhook+status+opt-out (S3-S6) inline — done. T3 service/controller/readiness (S2,S7) inline — done. T4 tests (S8) inline — done. T5 frontend (S7) inline — done. T6 docs (S9) inline — done. Route: all inline, no writer trigger.

## Log
L1 (2026-12-17): user request "WHATSAPP FASE 2 — INTEGRACIÓN REAL CON META CLOUD API" (see conversation). Migration V28 justified: opt-out rows have no app user; Meta owns template approval.
