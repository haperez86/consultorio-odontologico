# V23 — Documentos en Historia Clínica y en el Plan (un único PDF oficial)
Rama: feat/documents-professional-link · Estrategia: sin commit/push (autorización pendiente) · Runner: mvnw (JUnit) + ng test (Vitest).

## Specs
- S1 «CONDUCTOS y ORTODONCIA requieren un ítem válido del plan para emisiones nuevas.» Elegibilidad: ítem PENDIENTE o EN_CURSO y plan PROPUESTO o EN_CURSO (coherente con TreatmentPlanService.addItem/requireOpen).
- S2 «Si el paciente no tiene procedimientos: permitir registrar uno desde el flujo del consentimiento. Reutilizar el formulario y las validaciones del plan. No crear procedimientos ficticios.»
- S3 Clasificación PATIENT / HISTORY / TREATMENT_ITEM por tipo documental existente; `link_scope` es configuración controlada (código), no editable por el usuario; validada en backend y auditada.
- S4 Pestaña «Documentos» en Historia Clínica; bloque de documentos en cada procedimiento del Plan; consulta, vista previa, descarga, verificación de integridad; estado, fechas, participantes, versión de plantilla; filtros por clasificación; históricos sin asociaciones visibles.
- S5 «El mismo documento oficial debe aparecer en ambos lugares. No dupliques archivos ni PDF.»
- S6 Nuevas relaciones validadas en backend; auditoría de relaciones; permisos existentes; documentos firmados inmutables.
- S7 Conteo histórico 8080 (solo lectura), sin backfill: resultado 0 documentos (sonrisa_dev, localhost:5432, Flyway 19).
- S8 Sin migración Flyway (V20 reservado, sin outOfOrder). No tocar V20/V21/V22.

## Tareas
- [x] T1 Backend: DocumentLinkPolicy + validación en create + auditoría DOCUMENT_LINKED/DOCUMENT_LINK_REJECTED + SummaryView ampliado + filtro treatmentItemId (S1,S3,S5,S6) — inline
- [x] T2 Pruebas backend V23-01..17 (S1-S6) — inline
- [x] T3 Frontend: lista reutilizable, pestaña Historia, bloque en Plan, registrar procedimiento desde consentimiento (S2,S4,S5) — delegado (sonnet-developer)
- [x] T4 Chrome + responsive + evidencias (S4)
- [x] T5 Cierre: suites completas, informe

## Log
L1 (usuario, 15/12/2026): «V23 — CIERRE DE DECISIONES Y PREPARACIÓN DE IMPLEMENTACIÓN … El objetivo es que el odontólogo pueda consultar el documento firmado desde la historia clínica y desde el procedimiento correspondiente, utilizando un único archivo oficial. No dupliques documentos ni alteres los históricos.»
L2: La «propuesta» con los 17 casos V23-01..V23-17 no está en el repositorio ni en esta sesión; los 17 casos se definen aquí a partir de la lista de validaciones del mensaje (ver INDICE de evidencias).
