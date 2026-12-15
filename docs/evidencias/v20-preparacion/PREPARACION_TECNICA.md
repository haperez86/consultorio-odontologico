# V20 — Preparación técnica (DP-04, datos clínicos de ortodoncia)

**Estado: DISEÑO TÉCNICO APROBADO (15/12/2026, §13). IMPLEMENTACIÓN BLOQUEADA por la ratificación de la clínica (Q1–Q15 sin responder).**
Fecha: 15/12/2026. Rama `feat/documents-professional-link`, base `90f5a78`. Inspección de solo lectura: sin migraciones, sin cambios de esquema, sin código de V20.
Fuente funcional: `Manuales_Salud_Estetica_Dental/Propuesta_V20_DP04_Datos_Clinicos_Ortodoncia.md` y `Ratificacion_Clinica_DP04_V20.md` (fuera del repositorio). Este documento no sustituye la decisión clínica.

## 1. Estado de las preguntas Q1–Q15

El documento de ratificación tiene **todas las casillas en blanco** (A/AO/M) y la sección 5 sin nombre, registro, fecha ni firma. **Ninguna pregunta está aprobada.** La columna «Por defecto» es la recomendación de la propuesta; si la clínica responde distinto, cambia lo indicado.

| # | Tema | Estado | Por defecto (propuesta) | Qué cambia si la clínica decide otra cosa |
|---|---|---|---|---|
| Q1 | Versión nueva de ORTODONCIA con espacio impreso para los 5 datos | PENDIENTE | Sí, tras experimento de ubicación | Sin ella no hay dónde imprimir (H3): bloquea la integración con el PDF. |
| Q2 | Los 5 obligatorios; «No aplica» solo en clase esqueletal y molar, con 2 justificaciones | PENDIENTE | Los 5 obligatorios | Cambia la matriz de validación y los CHECK de `value_kind`. |
| Q3 | Mostrar diagnósticos vigentes como referencia | PENDIENTE | Sí, solo referencia | Solo UI. |
| Q4 | Clase esqueletal/molar: texto libre o lista | PENDIENTE | Texto libre | Si es lista: tabla/CHECK de catálogo en V20. |
| Q5 | Dientes: lista validada FDI o texto libre | PENDIENTE | Lista validada | Texto libre elimina la validación V6 y la columna de piezas. |
| Q6 | Tiempo estimado: texto o cantidad+unidad | PENDIENTE | Texto libre | Cantidad+unidad añade 2 columnas y validación. |
| Q7 | Qué fecha es «FECHA: / /» | PENDIENTE | No se implementa | Fuera de V20 hasta responder (A9). |
| Q8 | Viñetas del protocolo (19): informativas o a marcar | PENDIENTE | Informativas | Si se marcan: nuevo grupo de selección (fuera del alcance previsto). |
| Q9 | Cambia el dato de origen de un valor confirmado | PENDIENTE | Solo avisar | Si exige reconfirmar: estado derivado `NEEDS_RECONFIRMATION` y evento de auditoría adicional. |
| Q10 | 13 casillas D2 igual para el odontólogo + procedencia | PENDIENTE | Sí | Si no, se retira A6–A8 del alcance. |
| Q11 | Permiso para confirmar | PENDIENTE | `clinical:write` + vínculo V16 | Si es separado: permiso nuevo `clinical:confirm` (seed de permisos, migración adicional). |
| Q12 | Quién confirma | PENDIENTE | Cualquier odontólogo con vínculo vigente | Si es solo el emisor: la confirmación depende del documento y no de la historia. |
| Q13 | Alcances de «arcada completa» | PENDIENTE | generalizado / superior / inferior / ambas (a confirmar) | Define el CHECK de `scope_code`. **Sin lista no se puede cerrar la columna.** |
| Q14 | Mínimos de caracteres de las justificaciones | PENDIENTE | Se fijan tras el experimento | Define límites de validación; el máximo de la breve sale de la medida real del mapa. |
| Q15 | Dos textos independientes (completa e impresa) | PENDIENTE (aprobada por la usuaria el 14/12, sin ratificación clínica) | Sí | Cambia `justification`/`printed_justification` y V13–V16. |

**Bloquean el esquema (V20.sql):** Q2, Q4, Q5, Q6, Q13, Q14, Q15. **Bloquean la plantilla/PDF:** Q1 y el experimento de ubicación. **Solo comportamiento/UI:** Q3, Q9, Q10. **Permisos:** Q11, Q12. **Fuera de alcance mientras no se respondan:** Q7, Q8.

## 2. Hallazgos de la inspección (verificados en el código actual)

| # | Hallazgo | Evidencia |
|---|---|---|
| T1 | Última migración: **V19**. V21, V22 y V23 no crearon migración, así que **V20 es el siguiente número libre y respeta la secuencia**. Flyway no tiene `outOfOrder`: si se crea otra migración antes de V20 (p. ej. V24), V20 ya no podría aplicarse después. **Regla: no tomar el número 20 para nada más.** | `db/migration` (V2…V19), `application.properties` |
| T2 | La propuesta (§6) pone `status` y `confirmed_by/at` en la misma fila del evento **y** exige historial append-only sin UPDATE. Son incompatibles: confirmar una versión existente obligaría a UPDATE. **Corrección propuesta: separar versión (contenido inmutable) de confirmación (fila inmutable aparte)**; `SUPERSEDED`/`NEEDS_RECONFIRMATION` se derivan en una vista. No cambia ninguna decisión clínica. | Patrón de triggers V17/V19 |
| T3 | Validación de piezas: existe `is_valid_fdi_tooth` (permanentes 11–48, temporales 51–85) y `Dentition` ADULT/TEMPORARY en el odontograma, pero **no hay dentición por paciente** persistida. V6 («válida para la dentición del paciente») se reduce a FDI válido, salvo que se decida otra cosa en Q5. | `V12`, `clinical/visual/domain/Dentition` |
| T4 | El mapa V18 de ORTODONCIA no tiene las 5 claves (H3) y el catálogo real no se siembra por migración: la plantilla vive en las bases aisladas de laboratorio. La versión nueva es **dato**, no esquema (mecanismo V18). | Propuesta §5; `V18` |
| T5 | El fingerprint de V22 incluye `values` (hash de `field_values`) pero no el snapshot clínico. V20 debe sumar una parte `clinicalValues`. Para no invalidar aprobaciones existentes, **la parte se agrega solo cuando el documento tiene snapshot** (los documentos actuales mantienen su fingerprint). Esto **modifica un archivo de V22** (`DocumentApprovalService`): necesita autorización explícita. | `DocumentApprovalService.fingerprint` |
| T6 | V23 ya obliga ítem de plan para ORTODONCIA y expone `treatmentItemId`: la sugerencia de A4 (diente del ítem) puede leerse del ítem vinculado al documento. | `DocumentLinkPolicy`, `treatment_item.tooth_code` |
| T7 | La emisión ya bloquea por selecciones D2 (`SelectionRules.missing`, `DocumentService` ~l.555). V20 añade una compuerta análoga para A1–A5. | `DocumentService` |
| T8 | La auditoría exige transacción (`AuditService.record` es MANDATORY) y los tipos son un enum sin CHECK en BD: añadir tipos no requiere migración (así lo hicieron V22 y V23). | `AuditEventType` |
| T9 | El vínculo profesional V16 está por documento (`document_professional_snapshot`). Confirmar en la **historia** (Q12 por defecto) requiere consultar el vínculo vigente del usuario, no un snapshot: hay que reutilizar el servicio de vínculos de V16, sin duplicarlo. | V16 |

## 3. Modelo de datos definitivo propuesto (para la migración `V20__orthodontic_clinical_values.sql`; NO creada)

```mermaid
erDiagram
    CLINICAL_RECORD ||--o{ CLINICAL_VALUE_VERSION : "acumula (append-only)"
    CLINICAL_VALUE_VERSION ||--o| CLINICAL_VALUE_CONFIRMATION : "se confirma (una vez)"
    CLINICAL_VALUE_VERSION }o--o| CLINICAL_VALUE_VERSION : "supersedes"
    PATIENT_DOCUMENT ||--o{ DOCUMENT_CLINICAL_SNAPSHOT : "congela al emitir"
    DOCUMENT_CLINICAL_SNAPSHOT }o--|| CLINICAL_VALUE_VERSION : "copia la versión confirmada"
    PATIENT_DOCUMENT }o--o| CLINICAL_VALUE_VERSION : "selecciones D2 (por documento)"
    CLINICAL_VALUE_CONFIRMATION }o--|| APP_USER : confirma
    CLINICAL_VALUE_VERSION }o--|| APP_USER : ingresa
```

### `clinical_value_version` (contenido inmutable)
`id`, `record_id` → `clinical_record`, `document_id` NULL (solo selecciones D2), `field_key` (`orthodontic_diagnosis`, `skeletal_class`, `molar_class`, `involved_teeth`, `estimated_treatment_time`, `selection.tratamiento`, `selection.extracciones`), `version_no`, `value_kind` (`VALUE`, `NOT_APPLICABLE`, `SCOPE_GENERALIZED`), `value_text` (lo que se imprime), `teeth smallint[]` (A4), `scope_code` (A4; CHECK según Q13), `selection_codes text[]` y `other_text` (D2), `justification` (completa, solo registro), `printed_justification` (breve, impresa), `source` (`CLINICAL_HISTORY`, `EXAM`, `TREATMENT_PLAN`, `DENTIST_ENTRY`), `source_ref_type`/`source_ref_id` (referencia informativa, sin copiar contenido), `action` (`TYPED`, `SUGGESTION_COPIED`, `SUGGESTION_EDITED`, `IMPORTED`), `reason` opcional, `supersedes_id` UNIQUE, `entered_by`, `entered_at`.
- Unicidad: `(record_id, field_key, COALESCE(document_id, '0000…'), version_no)` → el control optimista es un INSERT con `version_no = anterior + 1`; la violación de unicidad se traduce en 409 (caso de prueba 20).
- Checks: `NOT_APPLICABLE` solo para `skeletal_class`/`molar_class` y con ambas justificaciones no vacías; `SCOPE_GENERALIZED` solo para `involved_teeth`; piezas con `is_valid_fdi_tooth`; justificaciones nulas salvo `NOT_APPLICABLE`.

### `clinical_value_confirmation` (inmutable, máximo una por versión)
`id`, `version_id` UNIQUE → `clinical_value_version`, `confirmed_by` → `app_user`, `confirmed_at` (lo fija el servidor, `DEFAULT now()`), `confirmed_content_sha256` (sobre `value_kind` + `justification` + `printed_justification`, V16), `action` = `CONFIRMED_INDIVIDUAL`.
- **Vista `clinical_value_current`**: última versión por `(record_id, field_key, document_id)` con `status` derivado: `CONFIRMED` (tiene confirmación), `ENTERED` (sin confirmación), `SUPERSEDED` (existe una posterior), `NEEDS_RECONFIRMATION` (solo si Q9 = exigir y cambió `source_ref`).

### `document_clinical_snapshot` (congelado al emitir)
`id`, `document_id` → `patient_document`, `field_key`, `value_kind`, `value_text`, `teeth`, `scope_code`, `justification`, `printed_justification`, `source`, `confirmed_by`, `confirmed_at`, `source_version_id` → `clinical_value_version`, `confirmed_content_sha256`, `snapshot_sha256`, `created_at`. UNIQUE `(document_id, field_key)`. Se escribe en la misma transacción de la emisión.

### Triggers y garantías (patrón V17/V19)
1. Sin `UPDATE`/`DELETE`/`TRUNCATE` en las tres tablas (funciones `*_guard` y `*_no_truncate`).
2. `clinical_value_version.record_id` = `record_id` del paciente; `document_id` (si existe) debe pertenecer a ese `record_id`.
3. `document_clinical_snapshot`: el `record_id` del documento = `record_id` de la versión copiada; solo insertable mientras el documento se emite (no sobre emitidos).
4. Sin `patient_id` suelto; todo acceso resuelve paciente → historia → valores (404, no 403, si no coincide).
5. Rollback documentado en comentarios al pie (como V17); los datos clínicos no se borran.
6. `GRANT` a `${app_role}` solo `SELECT, INSERT`.

**Datos existentes:** ninguno se toca ni se rellena: los documentos emitidos antes de V20 quedan byte-idénticos y sin snapshot (md5 de `patient_document` antes/después, caso 18).

## 4. Backend previsto

| Pieza | Archivos (nuevos salvo indicación) |
|---|---|
| Migración | `db/migration/V20__orthodontic_clinical_values.sql` |
| Dominio/servicio | `clinical/orthodontics/application/OrthodonticValueService`, `OrthodonticRules` (matriz §13.2 de la propuesta: V1–V16), `OrthodonticSuggestions` (diente del ítem vinculado, diagnósticos vigentes como referencia; calculadas, nunca guardadas) |
| Persistencia | `clinical/orthodontics/persistence/ClinicalValueRepository` |
| API | `clinical/orthodontics/web/OrthodonticController`: `GET /api/patients/{patientId}/clinical-record/orthodontics`, `PUT …/{fieldKey}` (con `expectedVersionNo`), `POST …/{fieldKey}/confirm`, `GET …/{fieldKey}/history`. **Sin endpoint masivo** (V10). |
| Emisión | `documents/issuance/DocumentService` (compuerta A1–A5 + snapshot en la transacción), `FidelityPdfService.automaticValues` (dibuja desde el snapshot), `DocumentRepository` |
| Integridad | extender la verificación V15 con el snapshot |
| V22 (modificación aditiva, requiere autorización) | `DocumentApprovalService.fingerprint`: parte `clinicalValues` solo si hay snapshot |
| Plantillas | versión nueva de ORTODONCIA con mapa ampliado (dato, mecanismo V18); `TemplateService` sin cambios de esquema |
| Auditoría | `AuditEventType`: `CLINICAL_VALUE_ENTERED`, `CLINICAL_VALUE_SUGGESTION_USED`, `CLINICAL_VALUE_CONFIRMED`, `CLINICAL_VALUE_RECONFIRMATION_REQUESTED` (solo Q9), `DOCUMENT_CLINICAL_SNAPSHOT_FROZEN`, `DOCUMENT_CLINICAL_VALUES_BLOCKED`; con `recordId`, `fieldKey`, versión y actor, **sin el texto clínico** |
| Permisos | existentes (`clinical:read/write`, `document:*`); nuevo permiso solo si Q11 lo pide |

## 5. Frontend previsto

| Pieza | Archivos |
|---|---|
| Servicio y modelos | `features/clinical/orthodontics/orthodontics-api.service.ts`, `orthodontics.models.ts` |
| Pestaña «Ortodoncia» | `orthodontics-section.component.{ts,html,scss,spec.ts}`: 5 tarjetas (valor, origen, estado con texto e icono, «Confirmado por X el …»), «Usar sugerencia», «Confirmar» por valor, historial lateral/hoja, resumen «3 de 5 confirmados; faltan …», «No aplica» con las dos justificaciones y contador del límite de la breve |
| Integración | `clinical-record.page.{ts,html}` (sección `ortodoncia`, visible con `clinical:read`) |
| Borrador ORTODONCIA | `documents/patient/new-document.page.ts` y `document-detail`: valores confirmados en solo lectura, bloqueo con qué falta y enlace a la pestaña; reutiliza `linked-documents` sin cambios |
| Diseño | skills `disenador-ui-ux` y `odontologia-ui-ux`: móvil 360/390 una columna con acciones ≥ 44 px, tablet/escritorio dos columnas |

## 6. Pruebas necesarias

- **Funcionales de la propuesta:** los 20 casos de §9 y los Q2-01…Q2-39 de §13.3 (incluye Q2-26 en Chrome).
- **Adicionales por esta preparación:** (a) no existe UPDATE/DELETE/TRUNCATE sobre las tres tablas ni sobre la versión/confirmación por separado (T2); (b) una confirmación por versión (UNIQUE); (c) el fingerprint V22 de documentos sin snapshot no cambia (T5); (d) ORTODONCIA sin ítem sigue rechazada (V23); (e) sugerencia de A4 sale del ítem vinculado y nunca del de otro paciente; (f) un asistente recibe 403 en todos los endpoints nuevos; (g) migración limpia y desde V19 con md5 de `patient_document` y de las tablas V14–V19 idénticos; (h) regresión: suites actuales (602 backend / 387 frontend) sin cambios de resultado.
- **Chrome y responsive** en 360, 390, 768 y 1366 px.

## 7. Plan de ejecución cuando exista la ratificación (≈400 líneas por commit)

| Commit | Contenido | Riesgo |
|---|---|---|
| a | `V20.sql` + triggers + pruebas de migración | Alto (migración, persistencia): commit propio |
| b | Servicio/API/auditoría de valores + pruebas | Contenido |
| c | Emisión: compuerta, snapshot, verificación; **fingerprint V22 (aditivo)** | Alto (toca V22 y emisión): commit propio |
| d | Mapa/plantilla v2 tras el experimento de ubicación | Medio |
| e | Interfaz y pruebas | Contenido |
| f | Chrome, responsive y evidencias | — |

## 8. Bloqueos y decisiones que necesito

1. **Ratificación clínica DP-04** (Q1–Q15) firmada por el odontólogo responsable: sin ella no se crea V20.
2. ~~Autorización para tocar V22~~ **CONCEDIDA el 15/12/2026** (parte aditiva del fingerprint, T5) con la condición de retrocompatibilidad de §13.4. Se ejecutará en el commit c, cuando V20 se implemente.
3. ~~Corrección T2~~ **APROBADA el 15/12/2026** (§13.1).
4. **Experimento de ubicación** del mapa (Q1/Q14): necesita el DOCX original de ORTODONCIA (solo lectura).
5. **Q13** (lista de alcances): sin ella no se puede fijar el CHECK de `scope_code`.

## 9. Verificación de la ratificación (15/12/2026)

- Archivos de la clínica: solo `Ratificacion_Clinica_DP04_V20.md` y `.pdf`, ambos del 14/12/2026 18:20, sin modificar desde su generación. No hay versión devuelta, escaneada ni firmada en `Documents`, `Desktop`, `Downloads` ni en el repositorio.
- `.md` revisado línea a línea: 15 preguntas con A/AO/M vacías; sección 5 sin nombre, registro profesional, fecha ni firma. El PDF no pudo leerse como texto en este entorno (sin herramienta de extracción); su fecha/hora y tamaño coinciden con el documento generado, y no hay otro archivo que lo reemplace.
- **Clasificación: las 15 preguntas están «Sin respuesta».** Identificación del odontólogo, registro, fecha y firma: ausentes. Contradicciones: no aplica (no hay respuestas).
- Inconsistencia documental menor: `Resumen_Ejecutivo_Decisiones.md` (l. 69) dice «12 preguntas»; la propuesta y la ratificación tienen 15 (Q1–Q15). Conviene corregir el resumen cuando se actualice la documentación de la clínica.

## 10. Matriz de consecuencias técnicas por respuesta

A = Aprobado (como propone) · AO = con observaciones · M = requiere modificación. «Esquema» = afecta `V20.sql`; «Plantilla» = versión nueva de ORTODONCIA; «Código» = servicio/UI.

| # | Si A | Si AO / M (consecuencia) | Afecta |
|---|---|---|---|
| Q1 | Se crea versión nueva con mapa ampliado tras el experimento | M (no crear versión): los 5 datos no se imprimen (H3) y V20 pierde su fin documental; habría que redefinir el alcance | Plantilla |
| Q2 | 5 obligatorios; «No aplica» solo en A2/A3 | Cambiar cuáles son obligatorios → cambia la compuerta de emisión y los CHECK de `value_kind`; «No aplica» en otros campos → ampliar el CHECK | Esquema, código |
| Q3 | Diagnósticos vigentes como referencia | M: se quita el bloque de referencia (solo UI) | Código |
| Q4 | `value_text` libre (longitud a fijar) | Lista de clasificaciones → catálogo (tabla o CHECK) y selector en lugar de texto; el contenido de la lista lo define la clínica | Esquema, código |
| Q5 | `teeth smallint[]` validada con `is_valid_fdi_tooth` | Texto libre → se elimina la validación V6 y la columna; la sugerencia desde el plan pasa a texto | Esquema, código |
| Q6 | `value_text` libre | Cantidad + unidad → 2 columnas con CHECK y validación; cambia cómo se imprime | Esquema, código, plantilla |
| Q7 | (Respuesta = qué fecha representa) | Sin respuesta A9 sigue fuera; con respuesta se define si se agrega un campo de fecha al mapa | Plantilla |
| Q8 | Viñetas informativas, sin cambios | «A marcar» → nuevo grupo de selección D2 con 19 opciones (fuera del alcance previsto: reabre D2) | Plantilla, código |
| Q9 | Solo aviso informativo | «Exigir» → estado derivado `NEEDS_RECONFIRMATION` en la vista y evento de auditoría extra | Esquema (vista), código |
| Q10 | D2 igual, con procedencia por valor | M: A6–A8 salen del alcance y V20 queda solo con A1–A5 (se reduce la migración) | Esquema, código |
| Q11 | `clinical:write` + vínculo V16 | Permiso separado → `clinical:confirm` (migración de permisos, seed de rol DENTIST) | Esquema, código |
| Q12 | Cualquier odontólogo con vínculo vigente | Solo el emisor → la confirmación depende del documento, no de la historia; cambia el modelo (confirmación ligada a documento) | Esquema, código |
| Q13 | Lista cerrada de alcances (ej.: generalizado, superior, inferior, ambas) | La lista final define el CHECK de `scope_code`; **sin ella no se cierra la columna** | Esquema |
| Q14 | Mínimos fijados tras medir el mapa | Define límites de validación; el máximo de la breve sale de la medida real del mapa | Código, plantilla |
| Q15 | Dos columnas independientes (`justification`, `printed_justification`) | Un solo texto → una columna menos, sin V13–V16 de doble texto; cambia el hash de confirmación | Esquema, código |

## 11. Qué debe resolver exactamente la clínica

1. **Contestar las 15 preguntas** marcando A, AO o M, y firmar la sección 5 con nombre completo, registro profesional y fecha.
2. **Contenido concreto** (no basta marcar la casilla):
   - Q4: si es lista, la lista de clasificaciones esqueletal y molar.
   - Q7: qué fecha representa «FECHA: / /».
   - Q13: la lista final de alcances de «arcada completa».
   - Q14: mínimos de caracteres de la justificación completa y de la breve.
3. **Entregar el DOCX definitivo de ORTODONCIA** aprobado (o confirmar que el de `Experimento_Fase0/fieldmaps_d1d2/ORTODONCIA.docx` lo es).

## 12. Experimento de ubicación (estado)

No ejecutado. La instrucción lo condiciona al DOCX definitivo aprobado por la clínica, y esa aprobación no existe. Existe una copia del DOCX usada en D1/D2 (`Experimento_Fase0/fieldmaps_d1d2/ORTODONCIA.docx`, SHA-256 `4823528256084d2f…`, 14/12/2026 12:36) que **no se asume definitiva**. Cuando haya confirmación: inspección de solo lectura de las cinco etiquetas (están en una sola línea, H1), medida del espacio por clave, comportamiento de saltos de línea, y comparación de PDF con `tools/comparar_pdf.py`. Si no caben, se propone una versión nueva aprobada; la anterior no se sustituye.

## 13. Decisiones técnicas aprobadas (15/12/2026)

Registradas por instrucción expresa del responsable del proyecto. **No sustituyen la ratificación clínica:** V20 sigue bloqueada para implementar (§8).

### 13.1 Tres estructuras separadas (aprobado)
`clinical_value_version` (contenido), `clinical_value_confirmation` (confirmación) y `document_clinical_snapshot` (congelado al emitir), definidas en §3. Resuelve el hallazgo T2: ninguna fila necesita UPDATE.

### 13.2 Append-only con integridad relacional (aprobado)
Las tres son append-only (sin UPDATE, DELETE ni TRUNCATE; triggers del patrón V17/V19). Para que **cada confirmación corresponda a una versión exacta**, el esquema lo garantiza por relaciones y no solo por código:
1. `clinical_value_version` declara `UNIQUE (id, record_id, field_key, version_no)`.
2. `clinical_value_confirmation` guarda `version_id`, `record_id`, `field_key` y `version_no` y los une con **FK compuesta** `(version_id, record_id, field_key, version_no) → clinical_value_version`; `UNIQUE (version_id)` (una confirmación por versión) y `UNIQUE (id, version_id)`.
3. Un trigger de inserción recalcula `sha256(value_kind || justification || printed_justification)` de la versión referida y exige que sea igual a `confirmed_content_sha256`; una confirmación no puede declarar un contenido distinto del que existe.
4. `document_clinical_snapshot` referencia `(confirmation_id, source_version_id)` con **FK compuesta** a `clinical_value_confirmation (id, version_id)`: solo puede copiarse una versión **confirmada**, y su `confirmed_by`/`confirmed_at` son los de esa confirmación (trigger de coherencia).
5. Versión posterior = fila nueva (`supersedes_id` UNIQUE); la confirmación anterior no se transfiere: la versión nueva queda sin confirmar.

### 13.3 Vista `clinical_value_current` (aprobada)
Una fila por `(record_id, field_key, document_id)` con la última versión y su estado derivado: `CONFIRMED`, `ENTERED`, `NEEDS_RECONFIRMATION` (solo si Q9 = exigir). `SUPERSEDED` se consulta en el historial (versiones con sucesor). Es la única fuente que usan la emisión y la interfaz para «vigente».

### 13.4 Modificación aditiva y retrocompatible del fingerprint V22 (AUTORIZADA)
Cambio pendiente identificado y **no ejecutado**: en `DocumentApprovalService.fingerprint`, agregar la parte `clinicalValues` (hash de los `snapshot_sha256` del documento, ordenados por `field_key`) **únicamente si el documento tiene snapshot**. Sin snapshot, el mapa de partes y el hash resultante **no cambian ni en una clave**.

**Condición obligatoria — pruebas de retrocompatibilidad (a escribir con el cambio):**
| # | Prueba | Resultado esperado |
|---|---|---|
| RC-1 | Documento sin snapshot: el mapa de partes no contiene `clinicalValues` | Igual al actual |
| RC-2 | Fingerprint de referencia (valor fijo calculado con el código de `90f5a78` para un documento de prueba) frente al calculado tras el cambio | Idéntico |
| RC-3 | Documento emitido y aprobado antes de V20 | Sigue `APPROVED`, no pasa a `INVALIDATED` |
| RC-4 | Firma y enlace de firma de un documento anterior a V20 | Funcionan igual |
| RC-5 | Verificación de integridad de un documento anterior | Idéntica byte a byte |
| RC-6 | Documento ORTODONCIA con snapshot: la parte existe y el fingerprint incluye el snapshot | Presente y estable |
| RC-7 | Aprobación de un documento con snapshot, sin cambios posteriores | Sigue `APPROVED` |
| RC-8 | Comparación de la trazabilidad `fingerprintParts` de aprobaciones históricas | Sin diferencias |
Además: toda la suite de V22 (`DocumentApprovalV22Test` y regresiones) debe pasar sin modificar sus expectativas.

### 13.5 Flyway
`V20__orthodontic_clinical_values.sql` queda **reservado**: la última migración es V19 y ninguna otra versión puede tomar el número 20 (T1). Si surge una necesidad de esquema antes de V20, se consulta y se evalúa renumerar V20 antes de aplicarla, nunca activar `outOfOrder` sin decisión expresa.

## 14. Matriz de migración e implementación

| Commit | Contenido | Archivos | Depende de | Riesgo | Pruebas clave |
|---|---|---|---|---|---|
| a | Migración `V20` + triggers + FKs compuestas + vista | `db/migration/V20__orthodontic_clinical_values.sql` | Q2, Q4, Q5, Q6, Q13, Q14, Q15 (forma de columnas/CHECK) | Alto (datos/migración): commit propio | Instalación limpia y desde V19; md5 de `patient_document` y tablas V14–V19; sin UPDATE/DELETE/TRUNCATE; una confirmación por versión; hash de contenido; FK compuesta rechaza versión ajena; snapshot solo de versión confirmada; concurrencia por `version_no`; permisos (`SELECT, INSERT`) |
| b | Servicio, reglas, API, auditoría | `clinical/orthodontics/**`, `AuditEventType` | a; Q3, Q9, Q11, Q12 | Medio | Matriz V1–V16, Q2-01…Q2-39 (parte API), 403 asistente, 404 otro paciente |
| c | Emisión + snapshot + verificación + **fingerprint V22** | `DocumentService`, `FidelityPdfService`, `DocumentRepository`, `DocumentApprovalService` | a, b | Alto (contrato V22): commit propio | RC-1…RC-8, V22 íntegro, emisión bloqueada/permitida, snapshot inmutable |
| d | Versión nueva de ORTODONCIA con mapa ampliado | Datos de plantilla (V18), sin DOCX original | Q1, Q7, Q14 y **DOCX definitivo** | Medio | Experimento de ubicación, `tools/comparar_pdf.py`, hashes V18/V19 intactos |
| e | Interfaz «Ortodoncia» y borrador solo lectura | `features/clinical/orthodontics/**`, `new-document.page`, `document-detail` | b, c | Contenido | Specs de componentes; regresión 387 |
| f | Chrome, responsive y evidencias | `docs/evidencias/v20-*` | a–e | — | Q2-26, 360/390/768/1366 |

## 15. Bloqueos vigentes

| Bloqueo | Estado |
|---|---|
| Ratificación firmada Q1–Q15 (nombre, registro profesional, fecha, firma) | **Pendiente** |
| Definición de clasificaciones esqueletal y molar (Q4, si es lista) | **Pendiente** |
| Alcances de «arcada completa» (Q13) | **Pendiente** |
| Mínimos de justificación completa e impresa (Q14) | **Pendiente** |
| Versión definitiva del DOCX ORTODONCIA (y su experimento de ubicación, no ejecutado) | **Pendiente** |
| Autorización expresa de inicio del desarrollo | **Pendiente** |
| Modelo versión/confirmación/snapshot, vista y cambio aditivo de V22 | **Aprobados (15/12/2026)** |
