# V23 — Documentos en Historia Clínica y en el Plan (un único PDF oficial)

Estado: **CERRADA TÉCNICAMENTE** (backend 602 pruebas OK, frontend 387 OK + build OK, Chrome y responsive validados). Sin commit ni push. Sin migración Flyway (V20 sigue reservado).

## Reglas funcionales definitivas
1. **Elegibilidad de vínculo** (emisiones nuevas con procedimiento): ítem `PENDIENTE` o `EN_CURSO` **y** plan `PROPUESTO` o `EN_CURSO`. Coincide con `TreatmentPlanService.addItem/requireOpen` (un plan `COMPLETADO`/`CANCELADO` no admite ítems). Antes el backend no validaba estado; ahora sí, en `DocumentService.create`.
2. **CONDUCTOS y ORTODONCIA** exigen ítem válido (422 con mensaje claro, también para pacientes sin historia). Los demás tipos lo aceptan opcional.
3. **Sin procedimientos**: «Registrar procedimiento» dentro del consentimiento reutiliza el mismo formulario del plan (`sn-plan-item-form`) y las mismas validaciones del backend. Con plan abierto → `addItem`; sin plan → pide «Nombre del plan» (lo escribe el usuario) y crea plan + ítem. No se crea nada automático ni ficticio.
4. **`link_scope` controlado por tipo documental** (`DocumentLinkPolicy`, en código, no editable por el usuario ni por plantilla; sin migración):
   | Tipo (`doc_class` real) | link_scope | Ítem |
   |---|---|---|
   | `PROCEDURE_CONSENT` | TREATMENT_ITEM | opcional |
   | `PROCEDURE_CONSENT` con código CONDUCTOS u ORTODONCIA | TREATMENT_ITEM | **obligatorio** |
   | `HISTORY_FORM` | HISTORY | no aplica |
   | `COMPLEMENTARY_AUTH`, `SPECIAL_PROFILE`, `OTHER` | PATIENT | no aplica |
   Los códigos reales (CONDUCTOS, ORTODONCIA, TERCEROS_MOLARES) salen de las pruebas/evidencias; el catálogo no tiene seeds y la 8080 tiene 0 documentos, así que no se inventó ningún tipo.
   *Excepción justificada*: la política vive en código (no en BD) para no tomar un número de migración antes de que V20 se ratifique; cambiarla exige un cambio de código revisado, por eso no hay «cambio de configuración» que auditar, y sí se audita cada relación.
5. **Un solo archivo oficial**: Historia y Plan leen la misma lista (`GET /api/patient-documents?patientId=&treatmentItemId=`), mismo `id`, mismo SHA-256 y mismo PDF (`/pdf?file=final|issued`). No se copia ni regenera nada.
6. **Auditoría de relaciones**: `DOCUMENT_LINKED` (ids, alcance y clasificación; sin nombres ni contenido clínico) y `DOCUMENT_LINK_REJECTED` (motivo: `ITEM_REQUIRED`, `ITEM_NOT_OF_PATIENT`, `ITEM_NOT_ELIGIBLE`).
7. **Permisos existentes**: solo DENTIST lee/emite documentos y lee la historia (asistente/admin: 403, y la UI muestra «Sin acceso»). Documentos emitidos siguen congelados por trigger de BD (`record_id`/`treatment_item_id` no se pueden mover).
8. **Históricos**: documentos sin `record_id` se muestran en la sección «Documentos históricos sin asociación» (solo lectura, sin backfill, sin acciones de edición).

## Resultado del conteo histórico (solo lectura, script `v23_historicos_readonly.ps1`)
Destino verificado antes de ejecutar: host `localhost`, puerto `5432`, base `sonrisa_dev`, usuario de la aplicación; `BEGIN READ ONLY` + solo `SELECT`; Flyway 19. Credenciales no mostradas. Resultado (14/12 y 15/12 idénticos): **0 documentos** → con procedimiento 0, sin procedimiento (solo historia) 0, sin vínculo clínico 0; por tipo/estado: sin filas; CONDUCTOS/ORTODONCIA sin ítem: 0; vínculos cruzados entre pacientes: 0. Archivos: `conteo-historico-8080-resultado.txt`, `conteo-historico-script.sql`. No hubo backfill.

## Cambios
Backend: `DocumentLinkPolicy` (nuevo), `DocumentService` (validación, auditoría, `SummaryView` ampliado + `ParticipantSummary`, filtro `treatmentItemId`), `DocumentRepository` (`itemStatus`, `templateDocClass`), `PatientDocumentController` (parámetro), `DocumentRuleService.SetItem` y `TemplateService.CatalogEntry` (`linkScope`, `itemRequired`), `AuditEventType` (+2). Prueba nueva `DocumentLinksV23Test` (17 casos).
Frontend: `linked-documents.component` (nuevo), `plan-item-form.component` (extraído de plans-section), pestaña «Documentos» en `clinical-record.page`, bloque «Documentos» por ítem en `plans-section`, flujo en `new-document.page` (ítem obligatorio, «Registrar procedimiento»), modelos/API.

## Los 17 casos (la «propuesta» con V23-01..17 no estaba en el repositorio; se definieron desde las validaciones pedidas)
01 documento ↔ historia del mismo paciente + auditoría · 02 ítem elegible aceptado · 03 ítem ajeno rechazado + auditoría · 04 atención ajena rechazada · 05 CONDUCTOS sin ítem · 06 ORTODONCIA sin ítem (sin historia) · 07 tipos obligatorios con ítem elegible · 08 ítem REALIZADO rechazado · 09 ítem CANCELADO rechazado · 10 plan COMPLETADO rechazado · 11 plan CANCELADO rechazado · 12 tipo general sin ítem / sin historia = «sin asociación» · 13 lista por procedimiento + ítem ajeno 422 · 14 mismo SHA-256 en Historia y Plan = PDF servido, un solo registro · 15 roles · 16 política de `link_scope` · 17 firmado inmutable (UPDATE de ítem/historia rechazado por BD).

## Chrome (laboratorio aislado: PostgreSQL propio :57432 BD `sonrisa_v22_chrome`, backend :8091, frontend :4300; datos sintéticos)
| Flujo | Resultado |
|---|---|
| Pestaña Documentos en Historia + históricos sin asociación (2 documentos previos, historia abierta después) | PASS (`chrome/01`) |
| CONDUCTOS exige procedimiento; «Crear borrador» deshabilitado; paciente sin procedimientos | PASS |
| «Registrar procedimiento» desde el consentimiento (sin plan → nombre de plan + ítem) y preselección | PASS (`02`,`03`) |
| Borrador → emitir → aprobar (V22) → firma paciente y odontóloga → FIRMADO | PASS |
| Mismo documento en Historia (`04`) y en el ítem del Plan (`05`): mismo SHA-256 (prefijo `e980de0059ed`), servido = listado | PASS |
| «Verificar integridad» desde la UI | PASS (`06`) |
| Asistente: «Sin acceso»; API 403 (documentos y planes) | PASS (`08`) |
| Responsive 360/390/768/1366 (iframe mismo origen; anchos internos medidos 356/386/764/1362): Historia›Documentos, Plan›documentos del ítem, Registrar procedimiento | PASS: sin scroll horizontal, 0 elementos fuera de pantalla, botones ≥ 40 px, diálogo dentro de pantalla (`07`) |
Auditoría del laboratorio: `auditoria-relaciones-chrome.txt`.

## Pendientes / observaciones (no bloquean)
- Los rechazos de relación por rol (403) no generan evento de auditoría propio (heredado del diseño).
- En el Plan la tarjeta del documento es angosta en pantallas anchas (ocupa una columna del ítem).
- Spec intermitente ajeno a V23 (`version-review.page.spec.ts`, falló 1 vez bajo carga; aislado y en corrida completa pasa).
- Los 17 casos V23-xx son de esta implementación, no los de una propuesta previa que no pude leer.
