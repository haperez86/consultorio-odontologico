# V20 — Datos clínicos de ortodoncia y procedencia por valor (DP-04)
Estado: EN IMPLEMENTACIÓN LOCAL (autorizada el 15/12/2026, L6). Las decisiones clínicas Q1–Q15 siguen PENDIENTES DE RATIFICACIÓN CLÍNICA y se tratan como especificación técnica de trabajo, no como decisiones ratificadas. Rama: feat/documents-professional-link. Entrega: commits locales por unidad. Runner: backend `./mvnw test`, frontend `ng test`.
Diseño: `docs/evidencias/v20-preparacion/PREPARACION_TECNICA.md`. Fuente funcional: `Manuales_Salud_Estetica_Dental/Propuesta_V20_DP04_Datos_Clinicos_Ortodoncia.md`.

## Specs
- S1 Diagnóstico ortodóncico: «**Obligatorio.** No admite «No aplica».»
- S2 Clase esqueletal y clase molar: «**Obligatorio.** Admite «No aplica» con **dos justificaciones**.»
- S3 Dientes comprometidos y tiempo estimado: «**Obligatorio.** No admite «No aplica».»
- S4 «El sistema **puede sugerir** …, pero **nada queda confirmado hasta que el odontólogo lo confirma**, dato por dato. No hay confirmación masiva.»
- S5 «Cada dato confirmado guarda **de dónde viene, quién lo confirmó y cuándo**; esos datos de control **no se imprimen** en el consentimiento.» (`source`, `confirmed_by`, `confirmed_at`)
- S6 «Si se cambia después (valor o cualquiera de los textos), **se pide una nueva confirmación**.» Historial inmutable de valores.
- S7 «**No se puede emitir** el consentimiento con un dato obligatorio vacío, sin evaluar o sin confirmar.»
- S8 «Al emitir, los valores y sus textos **se congelan** … Los documentos ya emitidos no se alteran.»
- S9 «El sistema **no resume, genera, corrige ni transforma** ningún texto. Si la justificación breve **no cabe en el espacio del formato, se rechaza sin cortarla**.»
- S10 Restricciones: no modificar DOCX originales; no modificar V17, V18, V19, V21 ni V23. V22: solo la parte aditiva del fingerprint, AUTORIZADA el 15/12/2026 (L4), con pruebas RC-1…RC-8 de retrocompatibilidad.
- S11 Flyway: V20 es el siguiente número libre (última migración V19); no tomarlo para nada más.

## Tasks
- [x] T1 [B] Migración `V20__orthodontic_clinical_values.sql` + triggers + pruebas de migración (S6, S8, S11) — inline, Risk: item 1 (datos/migración): commit propio
- [x] T2 [B] Servicio/API/auditoría de valores y confirmación individual (S1–S6, S9)
- [x] T3 [B] Emisión: compuerta, snapshot, verificación y parte aditiva del fingerprint V22 (S7, S8, S10) — Risk: item 3 (contrato V22): commit propio, autorizado el 15/12/2026 (L4)
- [x] T4 [E] Versión candidata NO APROBADA de ORTODONCIA con mapa ampliado tras experimento de ubicación (S5, S9)
- [x] T5 [F] Interfaz «Ortodoncia» y borrador de solo lectura + pruebas
- [x] T6 Chrome, responsive y evidencias

## Contrato de implementación (compartido por backend [B], frontend [F] y experimento [E])
Rutas Windows relativas al repo. Todo texto de UI en español, sin la palabra «Sonrisa». Solo datos sintéticos.
**Claves de campo** (idénticas en BD, API, mapa V18 y snapshot): `orthodontic_diagnosis` «Diagnóstico ortodóncico» (VALUE) · `skeletal_class` «Clase esqueletal» (VALUE | NOT_APPLICABLE) · `molar_class` «Clase molar» (VALUE | NOT_APPLICABLE) · `involved_teeth` «Dientes comprometidos» (VALUE con `teeth[]` FDI | SCOPE_GENERALIZED con `scopeCode`) · `estimated_treatment_time` «Tiempo estimado de tratamiento» (VALUE). Q10 (procedencia de las selecciones D2 A6–A8) queda **fuera**: pendiente de la clínica; no se modelan.
**Fuentes (`source`)**: CLINICAL_HISTORY, EXAM, TREATMENT_PLAN, DENTIST_ENTRY. **Acciones**: TYPED, SUGGESTION_COPIED, SUGGESTION_EDITED.
**Configurable (preguntas clínicas pendientes; sin valores inventados)** en `application.properties`: `sonrisa.orthodontics.class-options` (lista separada por comas; vacía = texto libre, Q4), `sonrisa.orthodontics.scope-options` (vacía = alcance generalizado no ofrecido hasta que la clínica lo defina, Q13), `min-justification-chars` y `min-printed-chars` (por defecto 1 = no vacío, Q14), `printed-max-chars` (provisional, se afina con el experimento).
**API de la historia** `/api/patients/{patientId}/clinical-record/orthodontics` (clinical:read para GET; clinical:write para PUT/confirm; asistente/admin 403; paciente ajeno o sin historia 404):
- `GET` → `{recordId, canWrite, canConfirm, config:{classOptions:string[]|null, scopeOptions:string[], minJustificationChars, minPrintedChars, printedMaxChars}, fields:FieldState[], confirmedCount, pendingKeys:string[]}`
- `FieldState = {fieldKey, label, required:true, allowsNotApplicable, allowsScope, status:'EMPTY'|'ENTERED'|'CONFIRMED', current:Version|null, suggestions:Suggestion[], references:string[]}` (`references`: diagnósticos vigentes de la historia solo como referencia para el diagnóstico ortodóncico; nunca se prellena).
- `Version = {id, versionNo, valueKind:'VALUE'|'NOT_APPLICABLE'|'SCOPE_GENERALIZED', valueText, teeth:number[]|null, scopeCode, justification, printedJustification, source, action, enteredByName, enteredAt, confirmation:{confirmedByName, confirmedAt}|null}`
- `Suggestion = {source, originLabel, valueText, teeth:number[]|null, refId}` (calculada al consultar, nunca guardada; p. ej. TREATMENT_PLAN con el diente del ítem).
- `PUT /{fieldKey}` body `{expectedVersionNo (0 si no hay), valueKind, valueText, teeth, scopeCode, justification, printedJustification, action, sourceRefId?}` → crea siempre una versión **sin confirmar** → `FieldState`. 409 si `expectedVersionNo` no es la última; 422 con mensaje claro en español para las reglas de validación; contenido idéntico al vigente → 422 «No hay cambios respecto de la versión vigente.»
- `POST /{fieldKey}/confirm` body `{versionNo}` → confirma esa versión exacta (debe ser la vigente) → `FieldState`. Exige clinical:write y vínculo profesional V16 vigente (403 si no). `confirmed_at` lo fija el servidor.
- `GET /{fieldKey}/history` → `Version[]` de la más nueva a la más antigua. Sin endpoint masivo de confirmación.
**API del documento**: `GET /api/patient-documents/{id}/clinical-values` (document:read) → `{applies:boolean, ready:boolean, missing:[{fieldKey,label,reason:'EMPTY'|'ENTERED'|'INVALID'}], values:[{fieldKey,label,versionNo,valueKind,displayText,confirmedByName,confirmedAt}], snapshot:{frozenAt, snapshotSha256, entries:[{fieldKey,label,versionNo,valueKind,displayText,printedJustification,confirmedByName,confirmedAt}]}|null}`. `applies` = la versión de plantilla del documento declara en su mapa V18 las cinco claves (así las versiones/documentos anteriores y CONDUCTOS no cambian). Emitir con `applies` y valores sin confirmar → 422 «Faltan datos clínicos de ortodoncia por confirmar: …» sin documento parcial. Documentos emitidos conservan su snapshot inmutable.
**Impresión**: VALUE → valueText (o piezas FDI separadas por coma); SCOPE_GENERALIZED → texto del alcance; NOT_APPLICABLE → «No aplica» + printedJustification (jamás `justification`, nunca metadatos). Si no cabe: 422 «La explicación breve no cabe en el formato; redáctala de nuevo más corta.» sin truncar.
**Superficies**: [B] `backend/src/main/resources/db/migration/V20__orthodontic_clinical_values.sql`, `application.properties`, `backend/src/main/java/com/sonrisa/clinical/orthodontics/**`, `documents/issuance/{DocumentService,DocumentRepository,FidelityPdfService,DocumentApprovalService,PatientDocumentController}.java`, `audit/domain/AuditEventType.java`, pruebas backend. [F] `frontend/src/app/features/clinical/orthodontics/**`, `clinical/core/clinical-record.page.{ts,html,spec.ts}`, `documents/document.models.ts`, `documents/documents-api.service.ts`, `documents/patient/document-detail.page.{ts,html}`, specs de frontend. [E] evidencias y candidato de mapa (después de B; comparten `backend/target`, no correr maven a la vez).

## Log
L1 (usuario, 15/12/2026): «CONTINUACIÓN DEL DESARROLLO — ESTABILIZACIÓN Y PREPARACIÓN DE V20 … Mientras no exista ratificación clínica de DP-04: No crear migraciones V20. No modificar el esquema PostgreSQL. No implementar campos clínicos nuevos. … Deja todo preparado para iniciar la implementación en cuanto se apruebe el documento.»
L2 (15/12/2026): Q1–Q15 verificadas en `Ratificacion_Clinica_DP04_V20.md`: todas sin marcar, sin firma. Estado: pendientes.
L3 (15/12/2026): Hallazgo T2: la propuesta mezcla estado/confirmación en la fila con historial sin UPDATE; se propone separar versión y confirmación. Hallazgo T5: el fingerprint V22 necesita una parte aditiva.
L4 (usuario, 15/12/2026): «Apruebo separar el historial clínico y las confirmaciones en clinical_value_version, clinical_value_confirmation y document_clinical_snapshot … append-only … vista clinical_value_current … AUTORIZO la modificación aditiva del fingerprint V22 … Condición obligatoria: los documentos anteriores sin snapshot deben conservar exactamente el comportamiento de verificación actual. Añade pruebas de retrocompatibilidad. … V20 sigue bloqueada para implementación hasta recibir la ratificación clínica DP-04 Q1–Q15.»
L5 (15/12/2026): Decisiones registradas en `PREPARACION_TECNICA.md` §13–§15 (FKs compuestas que ligan confirmación a versión exacta y snapshot a versión confirmada; RC-1…RC-8; V20 reservado). Sin cambios de código ni esquema.
L6 (usuario, 15/12/2026): «V20 — IMPLEMENTACIÓN COMPLETA DE DATOS CLÍNICOS DE ORTODONCIA … AUTORIZACIÓN CONCEDIDA PARA INICIAR LA IMPLEMENTACIÓN LOCAL DE V20. … Las decisiones que todavía requieran ratificación de la clínica deben permanecer identificadas como pendientes de aprobación clínica.» Ruta: B y F en paralelo (superficies disjuntas), E tras B.

- L7 (2026-12-15): V20 verificado: backend 651/0 fallos, frontend 44 archivos OK + build OK, Chrome en laboratorio aislado, experimento de ubicación (candidato NO APROBADO). Evidencia en docs/evidencias/v20-datos-clinicos-ortodoncia/INDICE.md. Sin commit ni push.
