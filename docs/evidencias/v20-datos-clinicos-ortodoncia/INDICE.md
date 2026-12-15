# V20 — Datos clínicos de ortodoncia: índice de evidencias

Estado: **cierre técnico local**. Sin commit, sin push. Datos 100 % sintéticos. Las decisiones clínicas Q1–Q15 siguen **PENDIENTES DE RATIFICACIÓN CLÍNICA** (ver `../v20-preparacion/PREPARACION_TECNICA.md`).

## Resultados verificados
| Verificación | Resultado |
|---|---|
| Backend completo `./mvnw -o test` (BD aislada) | 651 pruebas, 0 fallos, 14 omitidas (602 previas + 49 de V20) |
| Pruebas V20 tras fijar `printed-max-chars=40` | 49/49 |
| Frontend `ng test` | 44 archivos OK (411 pruebas en la ejecución previa; sin cambios de expectativas) |
| `ng build` | OK (solo el aviso previo de presupuesto de `calendar-grid.component.scss`) |
| Migración V20 | aplicada por Flyway sobre BD aislada desde V19 (sin outOfOrder); prueba de actualización desde V19 y rollback manual en `OrthodonticsV20MigrationTest` |
| Chrome (laboratorio aislado) | ver abajo |

## Archivos
- `migracion/V20__orthodontic_clinical_values.sql`: 3 tablas append-only, vista `clinical_value_current`, FKs compuestas, triggers anti UPDATE/DELETE/TRUNCATE.
- `experimento/`: mapa candidato **NO APROBADO**, `RESULTS.md` con mediciones y límites (no sustituye la plantilla vigente; DOCX original intacto, SHA-256 `4823528256084d2f…`).
- `chrome/`: capturas, `snapshot_documento.json`, `aprobacion_v22.json`, `verificacion_integridad.json`.

## Recorrido Chrome / laboratorio (plantilla ORTODONCIA con mapa candidato)
1. Registrar diagnóstico → versión 1 «Sin confirmar», con origen y autor. ✅ UI
2. Clase esqueletal «No aplica» con dos textos independientes; clase molar; tiempo estimado. ✅ (API desde sesión)
3. Dientes: «Usar sugerencia» desde el plan → versión 1 sin confirmar, origen «Plan de tratamiento». ✅ UI
4. Confirmar individualmente (quién/cuándo visibles). ✅ UI (diagnóstico) y API (resto, uno por uno)
5. Modificar un valor confirmado → versión 2 sin confirmar; historial v1 confirmada / v2 sin confirmar. ✅ UI
6. Intentar emitir con pendientes → 422 «Faltan datos clínicos de ortodoncia por confirmar: …»; también con todos ingresados pero sin confirmar. ✅
7. Emitir con los cinco confirmados → snapshot congelado (huella `b258a247…`). ✅
8. Aprobación V22 → APPROVED; editar un valor vivo después de emitir **no** altera el snapshot ni la aprobación (sigue APPROVED). ✅
9. Firma del paciente → FIRMADO; verificación de integridad válida (original, emitido, final, copia diligenciada, firma). ✅
10. Documento firmado visible desde Historia → pestaña Documentos. ✅ (Plan lista el ítem de ortodoncia)
11. Responsive 360/390/768/1366 (iframe mismo origen): sin desbordamiento horizontal en la pestaña «Ortodoncia» ni en el detalle del documento. Objetivos <44 px solo en elementos preexistentes (enlace «Volver», «Saltar al contenido», botones de escritorio de 41 px); ninguno de los controles de V20. ✅

## Defectos encontrados y corregidos
- `FilledCopyV19MigrationTest` migraba a `LATEST` y esperaba «19»: fijado a `target("19")` (fixture; expectativas intactas).
- `printed-max-chars` provisional 60 excedía el espacio real de «Clase esqueletal»: bajado a 40 según el experimento; la prueba de emisión fija 60 para que el rechazo lo haga el motor.
- Doble punto «p. m..» en el bloque de valores congelados: texto reformulado.
- Prueba frágil `version-review.page.spec.ts` (carrera con `FileReader`): estabilizada por causa raíz.

## Limitaciones / pendientes (no son cierre técnico)
- Plantilla del laboratorio solo define firmante PACIENTE (las áreas del mapa no declaran DENTIST): la firma del ortodoncista no se probó. El mapa definitivo y el límite de caracteres los decide la clínica.
- Pasos de UI cubiertos por API: confirmaciones de 4 valores y «No aplica» (cubiertos además por pruebas de frontend y backend).
- Plan y Documentos: consulta verificada por texto; sin captura dedicada.
- Q1–Q15 (listas de clases, alcance generalizado, mínimos, DOCX definitivo, Q10, Q7/Q8) pendientes de la clínica.

## Revisión independiente (15/12/2026, solo lectura, análisis estático)
Dos revisores generales (seguridad/migración y fingerprint/retrocompatibilidad). Los revisores nativos `review-risk` y `review-reliability` devolvieron «inspección incompleta» (sin herramientas de lectura) y **no cuentan como revisión**. No se ejecutó el ciclo nativo de review (requiere candidato commiteado y consentimiento).
Veredicto de ambos: **sin bloqueantes ni mayores demostrables**. Hallazgos menores:
1. `DocumentService.clinicalValues`: un documento ya emitido sin snapshot mostraría los valores vivos como suyos. **Corregido** (no borrador sin snapshot → `applies=false`). No ocurre hoy (las claves nacen en V20).
2. Carrera entre la compuerta y el congelado en `freeze()`: ante edición concurrente el trigger rechaza y la transacción hace rollback (sin PDF inconsistente); podría verse como 500 en lugar de 409. **No corregido** (no demostrado con prueba); riesgo residual.
3. El hash de confirmación no cubre el valor, solo tipo y textos; no es explotable porque la FK liga la confirmación a la versión inmutable. Informativo.
4. La inmutabilidad depende de que el rol de la aplicación no sea dueño de las tablas ni superusuario: **verificar en el despliegue**.
5. Pruebas: la alteración del snapshot se prueba sobre un solo campo; RC-6 usa el hash almacenado. Mejora opcional.
6. `FilledCopyV19MigrationTest`: fijado a la versión 19 (fixture); consignar el motivo en el commit.

## Defecto adicional encontrado al verificar
Mi `@TestPropertySource` en `OrthodonticsV20IssuanceTest` creaba un contexto de Spring extra y agotaba las 100 conexiones de PostgreSQL al final de la suite (23 errores en `FileStorageIntegrationTest`, que pasaba en aislado). Corregido sin contexto nuevo. Resultado final: **654 pruebas, 0 fallos, 17 omitidas** (14 + 3 del experimento, que requiere el formato privado).

## Límites de validación (no aprobados por inferencia)
- Confirmaciones de cuatro valores y «No aplica» hechas por API desde la sesión del navegador, no por la interfaz (el diagnóstico y la sugerencia sí por interfaz); sí cubiertas por pruebas.
- Firma del ortodoncista no probada: el mapa candidato solo declara firmante PACIENTE.
- Plantilla/mapa candidato **NO APROBADO**; no sustituye la plantilla vigente.
- Ratificación clínica Q1–Q15 **pendiente**.

## Plan de seis commits (no ejecutados)
Orden seguro (cada uno compila y pasa con los anteriores):
1. `feat(db): add V20 orthodontic clinical values migration` — `V20__orthodontic_clinical_values.sql`, `FilledCopyV19MigrationTest` (fixture a V19) + `OrthodonticsV20SchemaTest`, `OrthodonticsV20MigrationTest`.
2. `feat(clinical): orthodontic values with provenance and individual confirmation` — módulo `clinical/orthodontics/**`, `AuditEventType`, `application.properties` + `OrthodonticsTestSupport`, `OrthodonticsV20ApiTest`, `OrthodonticsV20ConfiguredApiTest`. Depende de 1.
3. `feat(documents): freeze clinical values at issue and add them to the V22 fingerprint` — `DocumentService`, `DocumentApprovalService`, `FidelityPdfService`, `PatientDocumentController` + `OrthodonticsV20Support`, `IssuanceTest`, `FingerprintTest`, `OrthodonticsMapCandidateExperimentTest`. Depende de 1–2.
4. `feat(frontend): orthodontics tab and frozen values in document detail` — `frontend/.../clinical/orthodontics/**`, `clinical-record.page.*`, `document.models.ts`, `documents-api.service.ts`, `document-detail.page.*` + sus specs. Depende de 2–3 (API).
5. `test(frontend): stabilize version-review spec` — `version-review.page.spec.ts` (independiente; puede ir primero).
6. `docs: V20 task log, technical preparation and evidence index` — `odd/tasks/v20-datos-ortodoncia.md`, `docs/evidencias/v20-preparacion/PREPARACION_TECNICA.md`, `INDICE.md`, `experimento/RESULTS.md`.
Nota: la petición agrupa «pruebas» como un grupo propio; aquí cada prueba viaja con su código para que cada commit sea verde. Fuera de git: binarios, capturas, JSON de evidencia y el mapa candidato (ignorados), y cualquier DOCX original.
