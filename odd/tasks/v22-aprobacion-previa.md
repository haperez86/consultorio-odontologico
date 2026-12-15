# V22 — Aprobación formal del odontólogo antes de la firma
Rama: feat/documents-professional-link (HEAD inicial 7d50f66). Estrategia de entrega: local, sin commit/push (lo prohíbe el pedido). Runner: backend `./mvnw` (JUnit), frontend `ng test`/`ng build`.

## Specs
- S1 «Implementa una lista de revisión previa a la aprobación» — 12 confirmaciones explícitas del odontólogo, separadas de las validaciones automáticas.
- S2 «Aprobar para firma» solo habilitado con checklist completo, odontólogo autorizado, PDF verificable, datos obligatorios confirmados, participantes válidos.
- S3 «El motivo del rechazo debe ser obligatorio y quedar registrado en auditoría»; «Devolver para corrección».
- S4 «Si se modifica cualquier dato que afecte al documento aprobado, debe invalidarse la aprobación anterior»; «Al iniciar la firma, vuelve a comprobar que el documento coincide con la versión aprobada».
- S5 Evidencia inmutable: ids, odontólogo, identidad profesional, fecha/hora y zona horaria, checklist, motivo, versión de plantilla, hash PDF diligenciado, hash mapa, hash PDF base. «No elimines eventos anteriores».
- S6 Aprobador = odontólogo responsable (V16): usuario activo, DENTIST, vinculación vigente, perfil activo. ADMIN/ASSISTANT/sin vinculación rechazados. «No crees permisos nuevos». Validación en backend y frontend.
- S7 Bloqueo de firma sin aprobación: firma en persona, enlaces, firma por enlace. «Los documentos históricos anteriores a V22 no deben reabrirse ni bloquearse retroactivamente.» No declarar envíos externos.
- S8 UI «Revisión y aprobación profesional» (PDF, datos, checklist, estado, historial; acciones «Aprobar para firma», «Devolver para corrección», «Consultar aprobación», «Consultar historial»); 360/390/768/1366 px.
- S9 Sin migración fuera de secuencia (V20 reservado), sin `outOfOrder`. No implementar V20/V23.
- S10 Pruebas backend (17 casos), frontend, Chrome (14 escenarios), evidencias en `docs/evidencias/v22-aprobacion-previa/`.

## Diseño (decisión del orquestador)
- Persistencia: `audit_event` (V3, append-only, jsonb) con tipos DOCUMENT_REVIEW_REQUESTED / DOCUMENT_APPROVED / DOCUMENT_CORRECTION_REQUESTED / DOCUMENT_APPROVAL_INVALIDATED. Sin migración → V20 no se compromete.
- Documento histórico = sin evento REVIEW_REQUESTED (se registra al emitir, misma transacción).
- Huella (fingerprint) SHA-256 sobre PDF emitido, mapa, PDF base, plantilla, field_values, participantes, representantes, snapshot profesional; recalculada al firmar.
- Estados derivados (sin tocar CHECK de `patient_document`): NOT_REQUIRED, PENDING_REVIEW, REQUIRES_CORRECTION, APPROVED, INVALIDATED.
- Documento emitido está congelado por trigger (V14): "corrección de contenido" = anular + nuevo documento; la re-aprobación del mismo documento cubre cambios en representante/profesional.

## Tasks
- [x] T1 S2,S3,S5,S6 Backend servicio de aprobación + endpoints (inline)
- [x] T2 S4,S7 Gate de firma + invalidación (inline)
- [x] T3 S10 Pruebas backend (inline)
- [x] T4 S8 Frontend (por definir ruta)
- [x] T5 S10 Chrome + evidencias + informe

## Log
L1 (2026-12-15) Pedido original: ver prompt «V22 — IMPLEMENTACIÓN DE APROBACIÓN FORMAL DEL CONSENTIMIENTO ANTES DE LA FIRMA» (secciones 1–15), reproducido por referencia en la conversación.
