# WhatsApp: confirmación y rechazo de citas (V30)

Objetivo: el paciente confirma/rechaza su cita con botones de WhatsApp y la agenda lo refleja, sin cambiar el estado operativo de la cita. Rama `feat/documents-professional-link`. Sin commits (no autorizados). Runner: backend `./mvnw` (JUnit + MetaMockServer), frontend Angular (Vitest/Karma según proyecto).

## Specs
- S1 «Eliminar por ahora la variable `Profesional: {{4}}` de la plantilla.» No se toca el modelo de citas.
- S2 «La respuesta del paciente debe actualizar exclusivamente el registro de confirmación.» CONFIRMAR → CONFIRMADA; RECHAZAR → RECHAZADA; «Rechazar no cancela la cita.» Decisión funcional explícita: **excepción aprobada a FL-02 y RF-016** (que decían confirmar→CONFIRMADA y cancelar→cancela la cita). Documentarla sin editar silenciosamente la especificación.
- S3 Tabla `appointment_confirmation` (V30): cita, mensaje del outbox, wamid, token opaco, estados PENDIENTE/CONFIRMADA/RECHAZADA/SIN_CONTACTO/VENCIDA, fecha de respuesta, id del mensaje entrante, unicidad/idempotencia, auditoría.
- S4 Botones de respuesta rápida. Asociar por token opaco + wamid de contexto + teléfono coincidente; «Nunca buscar una cita por teléfono solamente.» Rechazar y auditar: token desconocido, solicitud vencida, cita cancelada o reprogramada, contexto que no corresponde, teléfono que no coincide. Respuestas inválidas/duplicadas/vencidas no modifican nada.
- S5 Recordatorios automáticos reutilizando outbox y adaptador; sin duplicados con `ReminderService`/`appointment_reminder`; configurable: anticipación, recordatorio adicional opcional, plazo para responder, comportamiento si no responde. «Todos los nuevos envíos automáticos deben quedar desactivados por defecto.»
- S6 Plantillas: revisar las 4, diseñar la de confirmación con botones, verificar UTILITY en la documentación de Meta, documentar nombre, variables, botones, payloads, idioma, categoría, estado pendiente. No activar ni enviar.
- S7 Agenda Angular: estado de confirmación, detalle de la solicitud, fecha/hora de respuesta, qué respondió, sin respuesta/vencida; separado del estado operativo.
- S8 Seguridad: `messagingEnabled=false`, `realSendEnabled=false`, 0 destinatarios, sin envíos reales, solo MetaMockServer y datos sintéticos, sin leer `.env`, sin push/merge/deploy, sin comandos Git destructivos.
- S9 Pruebas backend (confirmación, rechazo, duplicada, token desconocido, contexto incorrecto, teléfono distinto, vencida, cancelada, reprogramada, concurrencia, recordatorios apagados por defecto, sin duplicados viejo/nuevo) y frontend (estados, detalle, responsive, accesibilidad).

## Decisiones de diseño (mías, a revisar)
- D1 La asociación mensaje↔solicitud es `message_outbox.confirmation_id`; el wamid vive solo en `message_outbox.provider_message_id` (no se duplica).
- D2 Un token por solicitud; el recordatorio adicional comparte solicitud/token con el primero.
- D3 Primera respuesta válida es definitiva; otra distinta se rechaza (`ALREADY_ANSWERED`); cambios los hace el personal.
- D4 `no_response_action`: `MARK_EXPIRED` (default) o `KEEP_PENDING`.
- D5 Sin endpoint de reenvío desde la agenda (no está en el alcance de la 2.ª instrucción).
- D6 Recordatorio automático solo para citas PROGRAMADA/PENDIENTE_CONFIRMACION (futuras).

## Tasks
- T1 (S3) V30 + dominio + repositorios — inline — pendiente
- T2 (S5) ajustes de configuración end-to-end — inline — pendiente
- T3 (S4) botones al enviar (payload Meta) y token en el despacho — inline — pendiente
- T4 (S3,S5) solicitud al encolar, SIN_CONTACTO, reapertura — inline — pendiente
- T5 (S2,S4) procesamiento de la respuesta del webhook — inline — pendiente
- T6 (S5) planificador, vencimientos y compuerta con el simulador viejo — inline — pendiente
- T7 (S7) API de agenda + frontend — inline — pendiente
- T8 (S9) pruebas backend y frontend — inline — pendiente
- T9 (S6) documentación — inline — pendiente

## Log
- L1 (2026-12-21) Petición original: «Continúa el desarrollo a partir del diagnóstico realizado… Implementar el diseño propuesto de `appointment_confirmation`… botones de respuesta rápida… recordatorios automáticos… plantillas y Meta… agenda Angular… No realizar acciones fuera de este alcance sin consultarme primero.»


## Estado (2026-12-21)
T1-T9 implementadas y verificadas: backend ConfirmationFlowIntegrationTest 24/24 + MetaCloudIntegrationTest 28/28; frontend `ng test` 588/588 y `ng build` OK. Sin commits. V30 no aplicada a sonrisa_dev. Pendientes y resultado de la suite completa: docs/integraciones/WHATSAPP_FASE3_CONFIRMACION_CITAS.md secciones 7 y 9.
