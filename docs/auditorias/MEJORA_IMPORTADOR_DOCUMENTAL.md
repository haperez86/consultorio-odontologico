# Mejora del importador documental

Rama `feat/documents-professional-link`, base `2d4dc91`. Sin commits. Todas las cifras salen de ejecutar el importador (antes: commit base; después: árbol de trabajo) sobre copias de los 14 DOCX sin firma real. Historia Odontológica queda excluida (firma manuscrita real). Los originales no se tocaron (15 SHA-256 verificados iguales).

## 1. Arquitectura original del importador
`DocxImporter` → `DocxConverter` (lee OOXML, produce `DocumentContent`, campos `DetectedField(key,label,position)` y firmantes `DetectedSigner`). Un párrafo que solo contiene pares `Etiqueta:` + blancos se reescribe en etiqueta + campo (`FIELD_PAIR`); la clave sale del `FieldManifest` (coincidencia exacta) o de un slug ASCII. Un cuadro de texto con "firma/testigo/____" se convierte en un `SignatureBlock` cuyo título era todo el texto del cuadro y cuyo rol se infería por palabras. `TemplateService.upload` persiste los campos (tipo/origen del manifiesto, si no `TEXT`/`MANUAL`) y `suggestedSigners` cuenta los `SignatureBlock`. La geometría real de firma la valida el overlay (`FieldLocator.locateSignatures`, mínimo 60 × 24 pt) y fallaba en la primera área mala.

## 2. Problemas reproducidos (base, sobre los 14 DOCX)
- 125 de 267 campos detectados eran falsos: frases terminadas en `:` ("Comprendo que debo:", "Entiendo que…", "Se me informó que…", "Declaro…", "Autorizo…"), `firma`/`firma_2`/`firma_3`, y etiquetas con glifo (`ortodoncia_fija_convencional`, `superior_inferior_cuadrante`).
- Todos los formatos sugerían solo PATIENT (más el título falso "FIRMAS"); el pediátrico no detectaba al representante; PPR titulaba un firmante "Nombre: Registro profesional: Firma: Fecha: / /".
- "Nombre:" bajo "ODONTÓLOGO TRATANTE" se mapeaba a `patient_name`.
- Fechas `__/__/____` o ` / / ` no se reconocían (el encabezado "Historia clínica N.º / Fecha" quedaba sin campos).
- Las opciones Autorizo/No autorizo, Superior/Inferior no se reconocían como grupo.
- Prueba RED en el commit base (5 expectativas equivalentes sobre `fields()`): 5/5 fallan.

## 3. Solución técnica
Se extendió el importador existente; no hay importador nuevo ni migración.
- `FieldClassifier`: decide si una etiqueta es un campo. Rechaza declaraciones, etiquetas de firma ("Firma", "Firma del…"), continuaciones en minúscula y frases con verbo. Lo rechazado queda impreso y se registra en `review.notes`.
- Glifos: si la etiqueta contiene `■`, las opciones quedan impresas y solo el nombre real del blanco es campo ("■ Superior ■ Inferior Cuadrante" → `quadrant`). Una línea con varias etiquetas conserva sus campos y deja "Firma:" como texto.
- Fechas (`DateBlanks`): `__/__/____`, ` / / `, `DD/MM/AAAA`, `dd/mm/aa` y guiones se convierten en campos de tipo `DATE`; una fecha ya impresa ("12/03/2024") no es un blanco. `TemplateService` persiste `DATE` también para claves fuera del manifiesto. Validez de calendario: el backend ya la exige (ISO estricto) y el frontend usa `<input type="date">`; se añadió la prueba que faltaba.
- Firmantes: título de la caja = solo el rótulo ("ODONTÓLOGO TRATANTE"), nunca las etiquetas concatenadas (que quedan en una nota `SIGNATURE_IDENTIFIERS`); "FIRMAS" solo es título de sección; los rótulos de columna/encabezado heredan al cuadro "Firma:" siguiente; "PACIENTE O REPRESENTANTE LEGAL" es una sugerencia ambigua (PATIENT, alternativa LEGAL_REPRESENTATIVE, no confiable); la obligatoriedad nunca se infiere.
- Alcance por firmante: bajo un rótulo de participante, "Nombre/Documento" son `dentist_name`/`representative_name`/`witness_name` y `…_document`. Si hay varios rótulos seguidos sin etiquetas (diseño por tabulaciones) no se asigna a ninguno.
- Selecciones (`SelectionScanner`): grupos AUTHORIZATION, ARCH, YES_NO y OPTIONS (cajas marcadas). Son sugerencias; sin opción por defecto; no se vuelven campos de texto ni se persisten.
- Geometría: `FieldLocator.assessSignatures` (no lanza) devuelve COMPATIBLE / INSUFFICIENT / OCCUPIED (indicando DATE, IDENTIFIER o TEXT) / MANUAL_REVIEW; una medida negativa o un rótulo no localizado va a revisión manual, sin tamaño inventado. Mínimo 60 × 24 pt sin cambios; `locateSignatures` conserva su comportamiento estricto. En el DOCX, `SignatureBoxAssessment` (PLAUSIBLE / INSUFFICIENT / OCCUPIED / MANUAL_REVIEW) usa el tamaño declarado de la caja; PLAUSIBLE exige validar contra el PDF.
- `ImportedTemplate.review` (`ImportReview`) reúne todo lo anterior; constructor antiguo conservado.
- Manifiesto: `record_number` acepta "Historia clínica N.º" y "N.º" (antes quedaban `historia_clinica_n` / `n`).

## 4. Archivos modificados
Modificados: `DocxConverter`, `ImportedTemplate`, `FieldFiller`, `FieldLocator`, `TemplateService`, `field-manifest.json`, `TemplateApiIntegrationTest`, `DocumentTestSupport`, `DocumentIssuanceIntegrationTest`.
Nuevos (main): `ImportReview`, `FieldClassifier`, `DateBlanks`, `SelectionScanner`, `PlainLines`, `SignatureAssessment`. Nuevos (test): `DocxImporterReviewTest`, `SignatureAssessmentTest`, `ClinicFormatsImporterReportTest` (instrumento de medición, se omite sin variables de entorno). Sin cambios de frontend, sin migraciones.

## 5. Pruebas nuevas
- `DocxImporterReviewTest` (22): matriz completa — "Comprendo/Entiendo/Se me informó" sin campo; "Firma" aislada; etiquetas concatenadas; glifo fuera de la clave; claves únicas y reconocido vs a revisar; variantes de fecha y fecha impresa; Autorizo/No autorizo, Superior/Inferior, Sí/No, opción suelta; pediátrico (representante, odontólogo, testigo, sin PATIENT); alcance de "Nombre"; testigo sin obligatoriedad; ambigüedad paciente/representante; etiquetas concatenadas en caja; "FIRMAS" como título; geometría (sin medida, pequeña, ocupada, suficiente, sin tamaño de letra).
- `SignatureAssessmentTest` (6): área libre compatible, pequeña no compatible, ocupada (fecha / identificador), no localizable a revisión manual, informe completo aunque una falle.
- `TemplateApiIntegrationTest`: subida mantiene declaraciones fuera y tipa fechas como `DATE`.
- `DocumentIssuanceIntegrationTest`: fechas imposibles (`2025-02-30`, `2025-13-01`, `2025-02-29`), `30/02/2025` y `12/03/2024` → 400; `2024-02-29` → 200.

## 6–10. Resultados de los 14 documentos
Falsos antes = campos de la base que ya no se detectan (todos revisados: frases, `firma*`, etiquetas con glifo). Falsos después = 0 con el mismo criterio. Firmantes: PAC paciente, ODO odontólogo, REP representante, TES testigo, ORT ortodoncista; `?` no confiable, `(op)` "opcional" impreso. Firmas: estado por lugar "Firma:" en el PDF convertido (generador de ocurrencias, mínimo 60 × 24 pt).

| Documento | Campos falsos antes | Campos falsos después | Firmantes (antes → después) | Fechas | Selecciones | Firmas | Resultado |
|---|---:|---:|---|---|---:|---|---|
| Aclaramiento | 10 | 0 | PAC×1 → PAC?, ODO, TES(op) | 0 → 4 | 4 | ocup./ocup./OK | Mejora; firma 1–2 con texto en el área |
| Anestesia | 11 | 0 | PAC×1 → ODO, PAC?, TES(op) | 0 → 4 | 2 | peq./peq./peq. | Mejora; áreas < 24 pt |
| Carillas Estéticas | 8 | 0 | PAC×3, ODO, TES → PAC?, ODO, TES(op) | 0 → 3 | 1 | peq./peq./peq. | Mejora; áreas < 24 pt |
| Coronas Fijas | 8 | 0 | PAC, REP, ODO, TES → PAC?, ODO, TES(op) | 0 → 4 | 1 | peq./peq./peq. | Mejora; áreas < 24 pt |
| Exodoncia | 3 | 0 | PAC×4, TES → ODO, TES(op), PAC? | 1 → 1 | 2 | OK/OK/ocup. | Mejora; una firma ocupada |
| Ortodoncia | 15 | 0 | PAC → PAC?, ORT, TES(op) | 0 → 4 | 2 | ocup./ocup./OK | Mejora; mapa de referencia sigue válido |
| Paciente Crónico | 13 | 0 | PAC → ODO, TES(op) | 0 → 4 | 7 | peq./peq./peq. | Mejora; falta paciente (ver §12) |
| Paciente Pediátrico | 10 | 0 | PAC → REP, ODO, TES(op) | 0 → 4 | 4 | ocup./OK/peq. | Mejora; menor = paciente, representante firma |
| Prótesis Parcial Removible | 8 | 0 | PAC×3, ODO, TES → PAC?, ODO, TES(op) | 0 → 4 | 1 | revisar×3 | Mejora; geometría a revisión manual |
| Prótesis Total Removible | 9 | 0 | PAC → ODO, PAC?, TES(op) | 0 → 4 | 1 | peq.×3 | Mejora; áreas < 24 pt |
| Pulpectomía | 9 | 0 | PAC → PAC?, ODO, TES(op) | 0 → 4 | 1 | revisar×3 | Mejora; geometría a revisión manual |
| Pulpotomía | 7 | 0 | PAC → ODO, PAC?, TES(op) | 0 → 4 | 2 | peq.×3 | Mejora; áreas < 24 pt |
| Resinas | 7 | 0 | PAC → ODO, PAC?, TES(op) | 1 → 4 | 2 | n/m (cierre: 276×14 pt, insuficiente) | Mejora |
| Tratamiento de Conductos | 7 | 0 | PAC → PAC?, ODO, TES(op) | 1 → 1 | 2 | OK×3 | Mejora |

Totales: 267 → 208 campos; 59 campos falsos eliminados netos (125 falsos retirados, 66 blancos legítimos nuevos como fechas, `record_number`, `dentist_name`, `witness_*`, `quadrant`); 96 declaraciones y 9 grupos de identificadores de firma quedan como notas de revisión (nada se borra del texto).

- Fechas (§9): "Fechas" cuenta blancos de fecha detectados (encabezado y bloque de firmas); Conductos y Exodoncia solo detectan el encabezado (el resto usa tabulaciones sin marca de fecha).
- Selecciones (§9): AUTHORIZATION en Pediátrico (registros, uso académico) y Crónico (interconsulta, registros); ARCH (Arcada) en Carillas, Coronas, Exodoncia, Pulpectomía, Pulpotomía, Resinas, Conductos; el resto son listas de cajas (OPTIONS).
- Geometría (§10): los mismos veredictos que el validador estricto previo, ahora sin lanzar y con causa. Pulpectomía y PPR no localizan "Firma:" en la sección "FIRMAS" con este generador → revisión manual. Con generador por columna, Pediátrico sale OK×3 y Aclaramiento/Ortodoncia OK×3; los resultados dependen de la configuración, por eso no se declara compatible ningún formato por el importador.

## 11. Compatibilidad
`ClinicFormatsFidelityTest` con los mapas de referencia (Ortodoncia y Conductos) y los DOCX originales: pasa (placements y firmas, 0 píxeles fuera de los valores). Los mapas se anclan a etiquetas del PDF base, no a las claves del importador. Importar de nuevo un formato produce claves distintas en los casos corregidos (p. ej. `dentist_name` en vez de `patient_name`, `record_number` en vez de `historia_clinica_n`); versiones ya guardadas, documentos emitidos, hashes y firmas no se tocan. Los 13 `VAL_INV_*` y los borradores de Resinas no se leyeron ni modificaron.

## 12. Límites que requieren revisión humana
- Cajas dibujadas como formas (no texto) no se detectan: en Crónico y Pediátrico las listas "Señalar…"/"Autorizo la toma de…" quedan incompletas.
- Diseños por tabulaciones (Pulpotomía, Anestesia): los "Nombre:" no se pueden asignar a columna; quedan como `patient_*`.
- El paciente adulto no aparece como firmante en Crónico (encabezado de columna ausente); sin evidencia no se asume.
- Las listas de declaraciones con `■` se reportan como OPTIONS con la frase como etiqueta.
- La obligatoriedad de cada firmante y los textos legales siguen siendo decisión del consultorio. Ningún formato se declara listo para producción.
- La salida `review` no se persiste ni se muestra en la interfaz.

## 13. Suite y build
- Importador + overlay + subida + emisión: 94/94 verdes (focalizadas).
- Suite completa backend (una corrida válida): 864 tests, 0 fallos, 25 errores, 19 omitidos. Los 25 son las dos clases ambientales conocidas: `FileStorageIntegrationTest` (23) y `ClinicalRecordNumberV17MigrationTest` (2). Causa no confirmada. Una corrida previa, interrumpida por mí, falló además por conexiones de Postgres agotadas y se repitió.
- Frontend `ng test --no-watch`: 62 archivos / 557 tests OK. `ng build` producción: solo los 2 avisos de presupuesto SCSS de agenda, sin cambios.

## 14. Pendientes y recomendaciones
1. Mostrar `review` en la pantalla de revisión de la plantilla (campos a revisar, firmantes sugeridos, selecciones, geometría).
2. Ajustar el tamaño de las áreas de firma en los formatos marcados "peq." (decisión del consultorio; no se amplía automáticamente).
3. Obtener la Historia Odontológica vacía para incluirla.
4. Definir mapas de campos por formato antes de aprobar cualquiera.

---

# Fase de estabilización (sobre el mismo árbol, sin commits)

## 15. Integración de ImportReview
- **Decisión:** vista derivada, no persistida. `GET /api/document-templates/{id}/versions/{versionId}/import-review` (solo `template:manage`) vuelve a importar el original guardado (el importador es determinista) y devuelve `{ review, pdfSignatures, pdfMeasured }`. No hay tablas ni migraciones, no cambia el hash del contenido ni las versiones ya guardadas, y no escribe nada. Si la versión tiene mapa y PDF base persistidos, `pdfSignatures` trae la medida real de cada área (`FieldFiller.assessSignatures`); si no, `pdfMeasured=false` y la interfaz lo dice.
- **Interfaz:** en la revisión de versión, sección «Qué reconoció el importador» con botón «Ver revisión del importador» (solo carga al pedirla). Panel `app-import-review-panel`: requieren revisión manual (arriba), campos (Reconocido / Pendiente de revisión / Descartado), textos descartados por el importador, firmantes (Detectado / Confirmar el rol; opcional impreso; sin obligatoriedad), fechas, opciones (ninguna marcada), espacios de firma (Compatible / Insuficiente / Ocupada por texto / Revisión manual). Cada estado lleva icono y texto (`sn-status-badge`), no solo color.
- **Descartar:** un campo pendiente se puede quitar del borrador con «Descartar campo»; el cambio no se guarda hasta «Guardar campos» y el texto del documento no se modifica. Los ambiguos nunca se aprueban solos: la versión sigue necesitando enviar a revisión y aprobar.
- **Notas nuevas (conservadoras):** `AMBIGUOUS_COLUMNS` (varios rótulos de firmante seguidos: «Nombre/Documento» no se asigna a ninguna columna), `DRAWN_SHAPES` (formas sin texto: marcos o casillas no medibles; se cuentan, no se inventan), `KEY_CHANGED` (ver 16).

## 16. Estrategia de compatibilidad de claves
Causa: las claves salen del manifiesto o de un slug de la etiqueta; al mejorar el manifiesto o el alcance por rol, la misma etiqueta daba otra clave.
- Al subir una **nueva versión** de una plantilla, el importador recibe las claves de la versión anterior (por etiqueta normalizada; se usa el ancla original, no la etiqueta editada).
- Misma etiqueta ⇒ se conserva la clave anterior aunque hoy el manifiesto elegiría otra (`historia_clinica_n` se mantiene en vez de `record_number`).
- Etiquetas iguales en **roles distintos** no se mezclan: bajo un rótulo de firmante, «Nombre» sigue siendo `dentist_name`; si la versión anterior lo tenía como `patient_name`, **no se reasigna**: se conserva la clave nueva y se emite la nota `KEY_CHANGED` («patient_name -> dentist_name») para confirmación humana.
- Una etiqueta nueva nunca toma la clave de otro campo. Primera importación (sin historial): igual que antes.
- Las versiones guardadas, sus mapas (anclados a etiquetas del PDF, claves locales del mapa) y los documentos emitidos no se tocan.

## 17. Matriz de firmantes (14 documentos), contrastada con el texto impreso
Prueba `ClinicFormatsSignerMatrixTest` (con las copias privadas): compara el conjunto de sugerencias y exige que el texto del DOCX imprima el rótulo que respalda a cada rol. Verificación independiente por extracción de texto: los 14 imprimen «ODONTÓLOGO TRATANTE» (13; Ortodoncia imprime «ORTODONCISTA TRATANTE») y «TESTIGO (OPCIONAL)». Por eso no es un defecto que todos sugieran odontólogo y testigo: vienen del documento. Sin obligatoriedad en ninguno.

| Documento | Firmantes sugeridos | Observación |
|---|---|---|
| Aclaramiento, Anestesia, Carillas, Coronas, Exodoncia, PPR, PTR, Pulpectomía, Pulpotomía, Resinas, Conductos (11) | Odontólogo · Paciente (confirmar rol; alt. representante) · Testigo (opcional impreso) | «PACIENTE O REPRESENTANTE LEGAL» es ambiguo a propósito |
| Ortodoncia | Ortodoncista · Paciente (confirmar) · Testigo (opcional) | |
| Paciente Crónico | Odontólogo · Testigo (opcional) | encabezado del paciente impreso concatenado con el del odontólogo: no se inventa paciente |
| Paciente Pediátrico | Representante legal · Odontólogo · Testigo (opcional) | el menor es el paciente; sin firmante PATIENT |

Notas de revisión por documento (medidas): `AMBIGUOUS_COLUMNS` en Aclaramiento, Anestesia, Carillas, Ortodoncia, Pediátrico, PPR, Pulpectomía, Pulpotomía y Conductos; `SIGNATURE_IDENTIFIERS` en Carillas, Coronas y PPR; `DRAWN_SHAPES`=1 en los 14 (probablemente un marco decorativo; se reporta, no se interpreta).

## 18. Resultados de pruebas de reimportación
`DocxImporterKeyStabilityTest` (7): mismo DOCX dos veces → mismas claves y orden; reimportación con cambios de formato (espacios, longitud de blancos, fechas) → mismas claves; clave previa conservada frente al manifiesto nuevo; mismo rótulo en otro rol → `patient_name` + `dentist_name` + `KEY_CHANGED`; etiqueta nueva no toma claves ajenas; columnas ambiguas; formas sin texto. `TemplateApiIntegrationTest`: nueva versión idéntica conserva claves y orden, la revisión es de solo lectura y no la ve un ayudante. Mapas de Ortodoncia y Conductos (`ClinicFormatsFidelityTest`): pasan.

## 19. Capturas y validación visual (sesión DEMO real, desarrollo local)
- **Sesión:** inicio de sesión con la cuenta `admin@consultorio.test` autocompletada por Chrome, con autorización expresa en el chat; la contraseña no se vio ni se copió. Existen cuentas DEMO (auxiliar, odontólogo documentos, validación) pero sin contraseñas disponibles y no se restablecieron; el rol ADMIN ya gestiona plantillas, así que **no se creó ninguna cuenta temporal** (nada que desactivar). Uso de solo lectura sobre `VAL_INV_PACIENTE_PEDIATRICO` (versión 1, borrador): no se guardó, aprobó, activó ni emitió nada; no se pulsó «Descartar campo» ni «Guardar».
- **Backend reiniciado por el usuario** con el código de la rama (antes el endpoint daba «No static resource»).
- **Anchos reales:** el navegador no permite fijar ventanas de 1440/768/390/360, así que cada ancho se midió dentro de un `iframe` del mismo origen con ese `innerWidth` exacto (1440, 768, 390, 360 verificados) y se escaló solo para la captura.
- **Capturas** (fuera de Git): `C:\Users\haper\Documents\Manual_Sonrisa\Documentos_Cierre\importador\` — 14 imágenes: 1440 (4), 768 (2), 390 (4), 360 (4, incluida la de foco de teclado).

| Ancho | innerWidth | scrollWidth / clientWidth | Scroll horizontal | Desborde dentro del panel | axe (WCAG 2.2 AA + buenas prácticas) |
|---|---|---|---|---|---|
| 1440 | 1440 | 1425 / 1425 | No | 0 elementos | 0 violaciones |
| 768 | 768 | 753 / 753 | No | 0 | 0 violaciones |
| 390 | 390 | 375 / 375 (tras la corrección) | No | 0 | 0 violaciones |
| 360 | 360 | 345 / 345 | No | 0 | 0 violaciones |

(clientWidth descuenta la barra de desplazamiento vertical.) axe 4.14.1 instalado en una carpeta temporal fuera del repositorio y servido por un servidor local mío, ya apagado.

**Defectos que las capturas y axe destaparon y se corrigieron en esta fase:**
1. Campos «Descartado» que el borrador nunca tuvo (el borrador se importó con el importador anterior y sus claves difieren): ahora «No está en el borrador» con explicación; «Descartado» solo si la persona lo quitó en la sesión (prueba nueva).
2. Etiqueta y clave pegadas («N.°record_number»): espacio con CSS (Angular colapsa el espacio entre elementos).
3. Motivo de las áreas de firma en inglés («empty and at least the legible minimum»): ahora texto propio en español por estado, nombrando lo que ocupa el área.
4. Doble punto en «Opciones: … interceptivo..».
5. **axe, `label-content-name-mismatch` (serious, WCAG 2.5.3):** `aria-label` «Descartar el campo X» no contenía el texto visible «Descartar campo»; ahora «Descartar campo X».
6. **Scroll horizontal a 390 px (455 vs 375):** no era del panel sino del editor de campos existente: una clave de 60 caracteres (`se_me_ha_explicado_que_la_atencion_…`, falso positivo del importador anterior) no se partía. `overflow-wrap: anywhere` en el encabezado de la fila; el presupuesto SCSS de `version-review.page.scss` se mantuvo (sin subirlo).

**Resultados por criterio:**
- *Estados con icono y texto:* Reconocido, Pendiente de revisión, No está en el borrador, Descartado, Detectado, Confirmar el rol, Fecha, Confirmar el grupo, Compatible, Revisión manual; verificado visualmente en las capturas; nunca solo color.
- *Contenido real (pediátrico):* 2 avisos de revisión manual (columnas ambiguas; 21 formas sin texto), campos reconocidos y pendientes («Otro»), 7 textos descartados como declaraciones, firmantes Representante legal / Odontólogo / Testigo (opcional impreso) sin obligatoriedad, 4 fechas, 4 grupos de opciones (ninguno marcado), 1 espacio de firma medido en el PDF: 144 × 28 pt, Compatible.
- *Teclado:* Tab desde el inicio del panel llega al único botón «Descartar campo Otro» (`aria-label` con el texto visible), contorno de foco 2,7 px sólido, 156 × 44 px (≥ 44).
- *Contraste:* 161 nodos del panel verificados por axe, 0 violaciones; lo «incompleto» (selects con imagen de fondo del editor existente y el botón de menú de usuario) está fuera del panel y no se evaluó.
- *`role="alert"`:* el error al leer la revisión se prueba en la suite (no se forzó un error real en el entorno).
- *Móvil:* el panel pasa a una columna con la insignia sobre el texto; no hay tablas en el panel.
- *Observación no corregida (fuera de alcance):* a 768 px el riel lateral existente muestra una barra de desplazamiento horizontal interna.

## 20. Limitaciones restantes
- La vista se recalcula desde el original: no queda un registro de lo que se vio al subir.
- Cajas dibujadas como formas y diseños por tabulaciones solo se **avisan**; no se interpretan.
- Pulpectomía y PPR siguen en revisión manual de geometría; los demás tamaños dependen del mapa de cada formato.
- «Descartar» quita el campo del borrador, pero el texto con su marcador sigue en el contenido hasta que alguien lo rehaga.
- `document_date` es una sola clave para todos los «Fecha:».

## 21. Riesgos y decisiones pendientes
1. ¿Bloquear el envío a revisión mientras haya campos «Pendiente de revisión» sin decidir? Hoy no se bloquea (sería una regla nueva).
2. ¿Persistir la revisión con el borrador? Hoy no hace falta; requeriría columna o tabla.
3. Sin pendientes de capturas.
4. Pendiente de la validación visual: el riel lateral existente muestra una barra de desplazamiento horizontal interna a 768 px (no es del importador, no se tocó).
5. Pendiente de la validación visual: el `role="alert"` del error al leer la revisión solo está probado en la suite; falta provocar un error real y verlo en pantalla.
6. Avisos de presupuesto SCSS de agenda (`calendar-grid.component.scss`, `agenda.page.scss`): aceptados desde antes; no se subió ningún presupuesto.
7. Ninguna plantilla se aprobó ni activó; ningún formato se declara listo para producción.

## 22. Resultados de la fase
- Backend focalizado: importador, claves, matriz, API de plantillas: verdes. Suite completa: **874 tests, 0 fallos, 25 errores, 20 omitidos**; los 25 son `FileStorageIntegrationTest` (23) y `ClinicalRecordNumberV17MigrationTest` (2), las mismas dos clases ambientales de siempre (causa no confirmada; no se tocaron permisos de PostgreSQL).
- Frontend: **63 archivos / 569 tests** OK (tras la validación visual). `ng build`: solo los 2 avisos SCSS de agenda.
- Hashes de los DOCX originales: sin cambios.
