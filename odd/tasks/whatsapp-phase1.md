# WhatsApp Fase 1 — infraestructura de mensajería con proveedor simulado
Objetivo: módulo `messaging` desacoplado (puerto + outbox + adaptador simulado + pantalla). Rama `feat/documents-professional-link`, base `56ca36f`. Sin commits hasta autorización. Runner: backend `./mvnw test -Dtest=...`, frontend `npx ng test --no-watch`.

## Specs
- S1 "No implementar todavía envíos reales." Todo envío de prueba usa el adaptador simulado; nunca presentar un mensaje simulado como realmente enviado o entregado.
- S2 Interfaz `MessagingProvider`, implementación simulada y estructura preparada para Meta Cloud API (stub no habilitado).
- S3 "Cola Outbox transaccional", estados, "reintentos controlados", "Idempotencia de solicitudes", sin doble procesamiento.
- S4 La agenda usa eventos/mecanismos existentes; no duplicar lógica; no modificar funcionalidades de agenda.
- S5 Modelo: mensajes, destinatario, paciente, cita, tipo, plantilla, estado, id del proveedor, fechas, intentos, errores, historial de estados. "No guardar información clínica sensible".
- S6 Tipos: confirmación de nueva cita, recordatorio, cancelación, reprogramación. Fechas/frecuencias configurables, sin imponer valores. "Desactivadas por defecto".
- S7 Simulado: registrar solicitud, ids DEMO, simular estados/entrega/error, reintentos, idempotencia, historial. Identificado como SIMULACIÓN.
- S8 Configuración: proveedor, estado de conexión, número comercial, id de cuenta, id de número, token por mecanismo seguro (env; nunca frontend/BD/código/logs), plantillas, preferencias.
- S9 Consentimiento (`communicationAllowed`), mecanismo de baja, sin datos clínicos, auditoría, no procesar citas de pacientes que rechazaron, prevenir duplicados. No inventar textos legales.
- S10 Migración V27 (confirmada: última V26). No tocar V1–V26, no outOfOrder.
- S11 Pantalla de configuración WhatsApp (proveedor, conexión, notificaciones, plantillas, historial simulado) con el sistema de diseño.
- S12 Pruebas: creación, citas/pacientes, estados, idempotencia, errores, reintentos, doble procesamiento, outbox transaccional, consentimiento, auditoría, permisos.
- S13 Fuera de alcance: envíos/webhooks reales, recordatorios automáticos activos, Meta, cobros.

## API contract (`/api/messaging`, ProblemDetail en español en errores)
Permisos: `messaging:read` (GET), `messaging:config` (PUT), `messaging:send` (POST process/retry/cancel). Solo ADMIN los recibe en V27 (decisión de roles pendiente del consultorio).
- GET `/connection` -> `{provider:'SIMULATED'|'WHATSAPP_CLOUD', simulation:boolean, status:'SIMULATED'|'NOT_CONFIGURED'|'PENDING'|'CONNECTED'|'PAUSED'|'ERROR', displayPhone, displayName, wabaId, phoneNumberId, qualityRating, tokenConfigured:boolean, lastCheckedAt}` (nunca devuelve el token). PUT `/connection` `{provider, displayPhone?, displayName?, wabaId?, phoneNumberId?}` -> igual.
- GET/PUT `/settings` -> `{notificationsEnabled, notifyOnCreate, notifyOnCancel, notifyOnReschedule, remindersEnabled, reminderLeadMinutes:number|null, sendWindowStart:'HH:mm'|null, sendWindowEnd:'HH:mm'|null, simulationOutcome:'DELIVER'|'FAIL_TRANSIENT'|'FAIL_PERMANENT', maxAttempts:number}` (`maxAttempts` solo lectura). Todo `false`/`null` por defecto.
- GET `/templates` -> `[{id, code, kind, metaName, language, category, approvalStatus:'DRAFT'|'PENDING'|'APPROVED'|'REJECTED'|'PAUSED'|'DISABLED', bodyPreview, variables:string[], active}]` (solo lectura; sembradas en DRAFT, sin aprobación de Meta).
- GET `/messages?status=&appointmentId=&patientId=&limit=50` -> `[{id, kind:'REMINDER'|'CREATED_NOTICE'|'CANCELLED_NOTICE'|'RESCHEDULED_NOTICE', status:'PENDING'|'SENDING'|'SENT'|'DELIVERED'|'READ'|'FAILED'|'BLOCKED'|'CANCELLED'|'DEAD', simulated:boolean, provider, patientId, patientName, appointmentId, toPhoneMasked, renderedText, attempts, maxAttempts, errorCode, errorDetail, blockedReason, scheduledFor, createdAt, sentAt, deliveredAt, providerMessageId}]`.
- GET `/messages/{id}/history` -> `[{status, detail, at}]`.
- POST `/messages/process` (body `{}`) -> `{processed, sent, failed, blocked, retried}`; POST `/messages/{id}/retry`, `/messages/{id}/cancel` -> message.
`simulated=true` => la UI debe mostrar siempre "Simulado" (p. ej. "Entregado (simulado)") y un aviso de SIMULACIÓN; nunca "enviado/entregado" sin ese calificativo.

## Tasks
- T1 Migración V27 + permisos | inline | S3 S5 S6 S8 S10 | **hecho (V27 aplicada por Flyway en la suite)**
- T2 Dominio, puerto, repositorio, SimulatedProvider, stub Cloud | inline | S2 S3 S7 | **hecho**
- T3 Servicios: outbox/composer/dispatcher/idempotencia/reintentos, listener de eventos de agenda, auditoría | inline | S3 S4 S6 S9 | **hecho; hook de agenda por evento**
- T4 Endpoints y permisos | inline | S8 S11 | **hecho; /api/messaging/** authenticated + @PreAuthorize**
- T5 Pruebas backend | inline | S12 | **hecho: 12 outbox + 5 seguridad + 4 PhoneNormalizer**
- T6 Frontend `features/messaging` + ruta + menú + specs | delegated (writer, paralelo, superficie disjunta) | S11 | **hecho (62 files / 557 tests, build OK); mapa de motivos alineado por el parent**
- T7 Validación en navegador, build, informe | inline | S1 S11

## Log
- L1 (usuario, 2026-12-16): "IMPLEMENTACIÓN WHATSAPP — FASE 1 … Implementar la infraestructura real de Fase 1 … con pruebas completas utilizando un proveedor simulado." (texto completo en el mensaje del usuario; restricciones: no Finanzas F0–F5, no Administración, no firmas/documentos históricos, no commits/push/deploy).
- Decisiones: teléfono del paciente NO se persiste (solo enmascarado); el dispatcher lo lee en el momento del envío. Prefijo país configurable (`sonrisa.messaging.default-country-code`, supuesto 57). Agenda publica eventos Spring (`AppointmentMessageEvent` en `shared`), messaging los recibe BEFORE_COMMIT (misma transacción).
- 2026-12-16: AppointmentService: ademas del hook de eventos, un deadlock de PostgreSQL en INSERT solapado (carrera de la restriccion de exclusion) ahora responde 409 SLOT_TAKEN en vez de 500 (AppointmentConcurrencyTest quedo expuesto por el cambio de timing). AuthIntegrationTest: lista de permisos de ADMIN amplia con messaging:*. Risk: item 2 (SecurityConfig + permisos nuevos) y item 1 (migracion V27 aditiva).
