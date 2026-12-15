# Cierre V18 y avance V19 — evidencia

Entorno: solo desarrollo local. PostgreSQL aislado (puerto 57432), bases `sonrisa_v19` (instalación limpia V1→V19) y
`sonrisa_v19_upg` (copia de `sonrisa_v18`, actualizada V18→V19). `sonrisa_v17_chrome` y `sonrisa_v18` no se tocaron.
Datos y firmas sintéticos. Los PDFs derivan de formatos privados del consultorio: no van a Git (`docs/` no está versionado).

## V18 — cierre

| Pendiente | Resultado | Evidencia |
|---|---|---|
| C. PNG corrupto → HTTP 500 | Corregido: `SigningService.isDecodablePng` rechaza con 422 «La imagen de la firma no es válida.», sin PDF parcial, sin estado inconsistente, sin rutas ni excepciones en la respuesta. | `SignatureStrokeValidationTest` (2 pruebas: PNG válido, CRC corrupto, truncado, vacío, solo firma, texto, PDF disfrazado, 4001 px; verifica estado, evidencias, archivos). En Chrome no se puede generar un PNG corrupto desde el lienzo; se prueba por API/pruebas. |
| B. Firma de ORTODONCIA desde Chrome | Paciente y odontólogo firmaron con el lienzo (eventos de puntero) → FIRMADO; «Verificar integridad» desde la UI → «Integridad verificada». | `pdf/ORTODONCIA_ui_*` + `sha256_pdfs.txt`. Hash final en BD `1889c703…` = PDF descargado `1889c70321a6…`. PDF firmado: 18 imágenes frente a 6 del emitido (+12 = marcas de firma de 2 firmantes × 6 páginas); datos del paciente y del profesional presentes. |
| A. Regresión V17/D1/D2 en Chrome | Ver tabla siguiente. | — |

### A. Regresión en Chrome (base `sonrisa_v19`, backend 8082, `ng serve` 4300)

| Flujo | Resultado |
|---|---|
| N.º de historia clínica automático | Abrir la historia asigna HC-000001…HC-000004 (etiqueta «Automático»). |
| N.º físico | **No repetido en UI**: la asignación manual solo aparece en historias sin número (legado); una historia nueva ya nace con número automático. Cubierto por pruebas V17 (`ClinicalRecordNumber*`) y por la evidencia V17 anterior. |
| Restricción por rol | Asistente: 403 en asignar número, ver historia, ver documento, verificar y descargar copia; sin sesión: 401. |
| D1 adulto | ORTODONCIA: firman paciente (adulto) y odontólogo. |
| D1 menor | CONDUCTOS: exige representante legal (no se puede crear el borrador sin elegirlo); firma el representante; el menor queda «No requerida»; cierre con «Cerrar como firmado». |
| D2 selecciones obligatorias | «Faltan selecciones clínicas por confirmar para poder emitir»; el botón de emitir no emite sin confirmar. |
| D2 «Otro» exige descripción | Aparece el campo «Describe «Otro:» *» y la selección queda en «Cambios sin confirmar». |
| D2 opciones excluyentes | Marcar «No se consideran necesarias inicialmente» desmarca «Exodoncias terapéuticas». |
| D2 sugerencia de arcada desde el plan | **No repetido en UI**; cubierto por `ArchSuggestionFromPlanItemTest` (4 pruebas, pasan en el `clean verify`). |
| Emisión con activos V18 | Ambas emisiones usaron mapa + PDF base persistidos (hashes congelados = hashes de la versión). |

## V19 — copia diligenciada

Alcance documentado: «Copia diligenciada (`filled_docx_*`), aprobación previa al envío, procedencia/confirmación por valor».
**Contradicciones señaladas**: (1) el plan documentado asume un `DocxFiller` (edición del XML del DOCX); la arquitectura real
(Fase 0, V16–V18) y la instrucción de este pedido es superponer sobre el PDF base persistido con su mapa. Se implementó lo segundo.
(2) «Aprobación previa al envío» y «procedencia por valor (source/confirmed_by/confirmed_at)» no estaban entre las reglas del pedido
y no se implementaron (quedan pendientes; el envío/aprobación y la procedencia por valor son decisiones abiertas).

Diseño: la copia diligenciada es el PDF rellenado (datos verificados del paciente y del profesional, selecciones confirmadas, áreas
de firma vacías) que se emite y que luego firman los participantes. `V19__document_filled_copy.sql` la registra como artefacto
propio (`document_filled_copy`: documento, versión exacta de plantilla, archivo, SHA-256, hashes del mapa y del PDF base) en la misma
transacción de la emisión; apunta al mismo archivo del almacenamiento privado (sin duplicar bytes). Trigger: solo inserción, solo para
documentos emitidos, debe coincidir con el PDF emitido y con los hashes congelados; sin UPDATE/DELETE/TRUNCATE. Sin backfill.
API: `GET /api/patient-documents/{id}/pdf?file=filled` (hash verificado; 404 si no hay copia; 403/401 por permisos);
`POST …/verify` añade `filledCopy` y problemas `FILLED_COPY_*`. Frontend: botón «Descargar copia diligenciada» + hash y fila en la verificación.

| Prueba | Resultado |
|---|---|
| `FilledCopyTest` (6) | Registro desde activos de la versión, vínculo con la versión exacta, descarga y verify; firmar no cambia la copia y una versión nueva no la altera; BD rechaza cambios/inconsistencias; bytes alterados o ausentes se detectan y no se entregan; fallo al emitir no deja copia ni PDF huérfano; formatos estructurados sin copia, roles y 401. |
| `FilledCopyV19MigrationTest` (3) | Upgrade V18→V19 deja históricos idénticos y sin backfill; guard y privilegios; rollback documentado y re-migración. |
| Instalación limpia | `sonrisa_v19`: Flyway V1→V19 sin errores. |
| Upgrade real | `sonrisa_v19_upg` (copia de V18): V19 aplicada, huella md5 de `patient_document` idéntica antes/después (`datos/historicos_md5_antes_v19.txt`), 0 copias retroactivas, los 5 documentos históricos `verify` válido, `?file=filled` → 404. |
| Chrome ORTODONCIA y CONDUCTOS | Copia descargada = PDF emitido (mismo SHA-256: `a4b6fe7f…` y `33070618…`); tras firmar la copia no cambia; `verify` válido con `filledCopy.valid=true`. |
| Backend `./mvnw clean verify` | 560 pruebas, 0 fallos, 0 errores, 8 omitidas; jar generado. |
| Frontend `ng test` / `ng build` | 41 archivos, 338 pruebas OK; build OK (solo el aviso de presupuesto preexistente de `calendar-grid.component.scss`). |

## Reserva que permanece
Fidelidad contra Word **no certificada**: falta el PDF de referencia exportado por el consultorio desde Word.

---

# Validación final V19 (2026-12-14) — anexo

Se conserva todo lo anterior. Solo se añadieron dos escenarios, la conciliación de alcance y una regresión acotada.
Base aislada `sonrisa_v19` (V1→V19), backend 8082 y `ng serve` 4300 propios; datos sintéticos.

| Punto | Evidencia |
|---|---|
| Sugerencia de arcada en Chrome | `datos/escenario1_arcada.md`, `pdf/CONDUCTOS_arcada_ui_*.pdf`, `pdf/CONDUCTOS_arcada_ui_recorte_arcada.png`, `pdf/CONDUCTOS_menor_ui_recorte_arcada_superior.png` |
| Número físico en historia legada | `datos/escenario2_numero_fisico_legado.md` |
| Conciliación de alcance | `Manuales_Salud_Estetica_Dental\ (carpeta local fuera del repo) Conciliacion_Alcance_V19.md` (+ notas de puntero al final de `Plan_Implementacion_Por_Fases.md` y `Propuesta_Rediseno_Modulo_Documentos_Consolidada.md`; sus filas originales no se tocaron) |
| Hashes | `sha256_pdfs.txt` (acumulado) |

Regresión acotada (backend, un solo Maven): `ArchSuggestionFromPlanItemTest` 5, `ClinicalRecordNumberTest` 7, `ClinicalRecordNumberV17MigrationTest` 9,
`FilledCopyTest` 6, `FilledCopyV19MigrationTest` 3 → 30 pruebas, 0 fallos, 0 errores. Las 560 de backend y 338 de frontend aprobadas antes no se repitieron.
Limitación: la herramienta de Chrome no vuelca capturas a archivo; el registro de cada paso son lecturas del DOM y recortes del PDF.


## Anexo — decisión sobre pendientes (2026-12-14)
Procedencia por valor → V20; aprobación previa al envío → V22; V19 cerrada técnicamente. Documentado en `Conciliacion_Alcance_V19.md` del manual de decisiones. No se implementó V20, V21 ni V22.
