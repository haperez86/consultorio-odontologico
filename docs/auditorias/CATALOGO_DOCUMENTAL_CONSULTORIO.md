# Catálogo documental del consultorio — inventario y validación técnica

Fecha: 2026-12-17 · Rama `feat/documents-professional-link` (HEAD `0f473e0`) · Fase de **inventario, clasificación y validación técnica**: no se aprobó ni activó ninguna plantilla, no se emitió ningún documento y no se usaron datos reales.
Consolida `CIERRE_MODULO_DOCUMENTOS.md` (Resinas) e `INVENTARIO_Y_VALIDACION_DOCUMENTOS_CONSULTORIO.md` (5 formatos). Lo ya verificado no se repitió.

## 1. Alcance, protección y método

- Ubicación: `C:\Users\haper\Downloads\` (Descargas). Solo se procesaron los 15 DOCX odontológicos y el ZIP indicado; el resto de la carpeta no se inspeccionó.
- Originales: SHA-256 calculado antes y **recomprobado al final: los 15 DOCX y el ZIP siguen idénticos**. Trabajo en copias temporales; nada se movió, renombró ni borró. Documentos y evidencias fuera de Git.
- Conversión con el LibreOffice del proyecto (26.8.3.1). **No existe PDF exportado desde Word**: la fidelidad frente a Word sigue pendiente para todos.
- Las firmas se midieron con el validador del propio sistema (mínimo 60 × 24 pt) mediante mapas de prueba de una sola firma, una por cada aparición de «Firma:».
- Datos personales: ningún documento nuevo contiene números de identificación, correos, teléfonos ni imágenes de firma (cada uno trae una única imagen: el logo/marca de agua, idéntica en los diez, 227 087 B). **Única exclusión: Historia Odontológica** (firma manuscrita real y datos del profesional pre-impresos).

## 2. Inventario de archivos y ZIP

| Archivo | Tamaño (B) | SHA-256 (inicio) | Página PDF | Págs. |
|---|---|---|---|---|
| RESINAS | 297 925 | 62e85d96 | A4 | 4 |
| TRATAMIENTO DE CONDUCTOS | 345 910 | 43dcb7c2 | Carta | 6 |
| PULPOTOMIA | 331 542 | 21995822 | Carta | 6 |
| PULPECTOMIA | 366 641 | 174dba7a | Carta | 5 |
| HISTORIA ODONTOLÓGICA | 1 448 091 | 97669c8b | Carta | 2 |
| PROTESIS PARCIAL REMOVIBLE | 306 115 | 7b7f2b2d | Carta | 5 |
| PROTESIS TOTAL REMOVIBLE | 311 596 | 67416f46 | A4 | 4 |
| PACIENTE CRONICO | 338 344 | 78d381e1 | Carta | 6 |
| ORTODONCIA | 344 297 | 48235282 | Carta | 6 |
| PACIENTE PEDIATRICO | 329 273 | 03d199fd | Carta | 5 |
| EXODONCIA | 314 600 | 731a8990 | Carta | 4 |
| CORONA FIJAS | 348 259 | 15980fbc | Carta | 7 |
| ANESTESIA | 310 676 | bc8c9b03 | Carta | 5 |
| ACLARAMIENTO | 321 298 | 6a3a03e6 | Carta | 5 |
| CARILLAS ESTETICAS | 330 392 | 2de7eb92 | Carta | 6 |

- Los 15 son DOCX **editables**, sin controles de contenido, sin campos de formulario de Word y sin protección. Los blancos son líneas o cuadros de texto. Todos distintos entre sí por hash: **no hay duplicados** entre los archivos sueltos. Los nombres del archivo son «CORONA FIJAS» y «PROTESIS…» (sin tilde).
- **ZIP «TRATAMIENTO DE CONDUCTOS.zip»** (5 666 199 B, SHA-256 `02a2fce7…07026e`, sin carpetas): contiene **14 DOCX, todos byte a byte idénticos** a los sueltos (comparación SHA-256 completa). Es una copia de respaldo del catálogo; **no trae anexos, autorizaciones, imágenes ni versiones diferentes**, y no incluye RESINAS. Extraído solo en carpeta temporal; no se sustituyó ningún original.
- Faltantes: ninguno de los 15. No hay PDF, imágenes ni otras versiones relacionadas.

## 3. Tabla general

Clasificación = propuesta técnica a confirmar por el consultorio. «Firmas» = medición del validador por aparición de «Firma:» (mín. 60×24 pt).

| Documento | Encontrado | Formato | Clasificación | Conversión | Campos (importador) | Firmas | Compatibilidad | Estado |
|---|---|---|---|---|---|---|---|---|
| Resinas | Sí | DOCX A4 | Consentimiento específico | OK, tabla final partida | mapa propio 23 campos (en copia ajustada) | 276×14 ✗ | Requiere ajuste de firmas | Previo; borradores `VAL_RESINAS*` |
| Prótesis Parcial Removible | Sí | DOCX Carta | Consentimiento específico | OK; recuadro testigo recortado | 17 (≈8 falsos) | 161×14 ✗ | Requiere ajuste | Previo; `VAL_INV_PPR` |
| Ortodoncia | Sí | DOCX Carta | Consentimiento de tratamiento | OK, limpia | 28 (≈17 falsos); mapa de referencia 17 campos/3 firmas | ✓ (mapa existente aceptado) | **Compatible** (mejor candidato) | Previo; `VAL_INV_ORTODONCIA` con mapa |
| Exodoncia | Sí | DOCX Carta | Consentimiento específico | OK | 14 (3 falsos) | medición inválida (−27×40) | Requiere mapa propio | Previo; `VAL_INV_EXODONCIA` |
| Historia Odontológica | Sí | DOCX Carta | Formulario clínico (historia) | Convertida antes de detectar el dato; copias borradas | no evaluado | **firma real**; excluida | **Excluida** | Previo; sin borrador |
| Tratamiento de Conductos | Sí | DOCX Carta | Consentimiento específico | OK, 6 págs. | 18 (≈7 falsos) | ✓ en las 3 apariciones | **Compatible** (firmas) | Nuevo; borrador `VAL_INV_CONDUCTOS`* |
| Pulpectomía | Sí | DOCX Carta | Consentimiento específico | OK, 5 págs. | 19 (≈9 falsos) | ✓ en las 3 | **Compatible** (firmas) | Nuevo; borrador `VAL_INV_PULPECTOMIA`* |
| Pulpotomía | Sí | DOCX Carta | Consentimiento específico | OK, 6 págs. | 17 (≈6 falsos) | 122×13 ✗ | Requiere ajuste | Nuevo; `VAL_INV_PULPOTOMIA` |
| Prótesis Total Removible | Sí | DOCX A4 | Consentimiento específico | OK, 4 págs. | 17 (≈9 falsos) | 156×11 ✗ | Requiere ajuste | Nuevo; `VAL_INV_PTR` |
| Coronas Fijas | Sí | DOCX Carta | Consentimiento específico (tallado irreversible) | OK, 7 págs. | 21 (≈7 falsos) | 175×18 ✗ | Requiere ajuste | Nuevo; `VAL_INV_CORONAS_FIJAS` |
| Carillas Estéticas | Sí | DOCX Carta | Consentimiento específico (irreversible) | OK, 6 págs. | 20 (≈8 falsos) | 251×16 ✗ | Requiere ajuste | Nuevo; `VAL_INV_CARILLAS` |
| Aclaramiento | Sí | DOCX Carta | Consentimiento específico | OK, 5 págs. | 18 (≈10 falsos) | 2 de 3 con texto dentro del área; 1 ✓ | Ambiguo: revisar maquetación | Nuevo; `VAL_INV_ACLARAMIENTO`* |
| Anestesia | Sí | DOCX Carta | Consentimiento independiente / complementario (decide la clínica) | OK, 5 págs. | 19 (≈11 falsos) | 122×13 ✗ | Requiere ajuste | Nuevo; `VAL_INV_ANESTESIA` |
| Paciente Pediátrico | Sí | DOCX Carta | Consentimiento por perfil: menor de edad (representante) | OK, 5 págs.; tabla de control sola en la pág. 5 | 21 (≈9 falsos) | mixto: 1 con texto, 1 ✓, 1 de 489×16 ✗ | Requiere ajuste y modelo de firmante | Nuevo; `VAL_INV_PACIENTE_PEDIATRICO`* |
| Paciente Crónico | Sí | DOCX Carta | Consentimiento por perfil: condición sistémica + autorizaciones (interconsulta, registros) | OK, 6 págs. | 22 (≈11 falsos) | 122×15 ✗ | Requiere ajuste | Nuevo; `VAL_INV_PACIENTE_CRONICO` |

\* Estos cuatro borradores llevan **adjunto un mapa de prueba de una sola firma** (sin campos), creado por la medición; es reemplazable mientras la versión no se apruebe y debe sustituirse por el mapa definitivo. Todos los borradores están en `DRAFT`, sin aprobar, sin activar y sin documentos emitidos. Los falsos positivos son una estimación por patrón de clave (frases «Comprendo/Entiendo que…», «Firma», claves de más de 45 caracteres).

Resumen por estado: **previamente evaluados** 5 · **nuevos evaluados** 10 · **faltantes** 0 · **duplicados** 0 (solo el ZIP, que repite 14) · **excluidos por protección de datos** 1 (Historia) · **técnicamente compatibles en firmas** 3 (Ortodoncia, Conductos, Pulpectomía) · **requieren ajustes** 11 · **pendientes de aprobación clínica/legal** todos.

## 4. Hallazgos por documento (nuevos)

**Procedimientos endodónticos — no fusionar.** Conductos, Pulpectomía y Pulpotomía comparten estructura (paciente, odontólogo, diente a tratar, anestesia local, imprevistos, alternativas, indicaciones) pero tienen contenido propio: Conductos añade «Complicaciones técnicas específicas» y «Accidentes relacionados con los irrigantes»; Pulpectomía, «Irrigantes y medicamentos intracanales» y «Necesidad de tratamiento definitivo»; Pulpotomía, «Biomateriales utilizados» y «Controles clínicos y radiológicos». Son consentimientos específicos distintos. En Pulpotomía no se identificó en el texto extraído un encabezado de firmante «paciente»: verificar visualmente con la clínica.

**Prótesis Total Removible** (A4, como Resinas; el resto es Carta): consentimiento específico, con estructura paralela a Prótesis Parcial (no se asume relación entre ambos).

**Coronas Fijas y Carillas:** consentimientos específicos con sección de «naturaleza irreversible»; ambos tienen selección de arcada/dientes. En Coronas el importador sugirió además LEGAL_REPRESENTATIVE.

**Aclaramiento:** dos de las tres líneas de firma tienen texto dentro del área medida (la marca de agua y la maquetación se superponen); revisar con la clínica antes de definir el mapa.

**Anestesia:** documento con título propio («Consentimiento informado para la administración de anestesia local»), pero **otros ocho consentimientos (Exodoncia, Carillas, Coronas, Conductos, Pulpectomía, Pulpotomía, Pediátrico y Crónico) ya incluyen una sección de riesgos de la anestesia local**. Si es obligatorio, recomendable u opcional además del específico lo decide la clínica.

**Paciente Pediátrico:** es consentimiento por perfil, no por procedimiento. Tiene datos del menor, datos del padre/madre/representante, autorización de registros clínicos y radiográficos (Autorizo / No autorizo) y de uso académico de imágenes (Autorizo / No autorizo), más firmas de representante, odontólogo y testigo opcional. El importador trata al menor como el paciente que firma (sugiere solo PATIENT) y detecta solo la relación del representante; **no modela al representante como firmante principal ni las dos autorizaciones como selecciones**. No se impuso ningún requisito legal.

**Paciente Crónico:** consentimiento por perfil sistémico con declaración de antecedentes, consideraciones por condición (cardiovascular, anticoagulados, diabetes, hipertensión, inmunocomprometidos, bifosfonatos), y autorizaciones de interconsulta médica y de registros clínicos. La extracción muestra un texto mezclado «REPRESENTANTE… ODONTÓLOGO TRATANTE… LEGAL» en el bloque de firmas: puede ser un solapamiento real del original; confirmar visualmente.

**Historia Odontológica** (ya evaluada): formulario clínico con datos del paciente, motivo, anamnesis SÍ/NO, examen físico, odontograma como imagen y diagnóstico/plan. **No se incorporó una segunda historia clínica**: el sistema ya tiene anamnesis, diagnóstico y odontograma estructurados. Falta que la clínica diga si este formulario es la historia principal o un complemento. Necesita **plantilla vacía sin firma escaneada ni identificación pre-impresa**.

## 5. Problemas que requieren corrección de software (tareas independientes, no aplicadas)

1. **Importador estructurado:** convierte frases legales («Comprendo/Entiendo que…», «Se me informó que…») y la palabra «Firma» en campos (6–11 por documento); incluye glifos de casilla en etiquetas; no reconoce el número de historia en algunos formatos.
2. Firmantes sugeridos incompletos o erróneos: solo PATIENT en la mayoría; pediátrico sin representante como firmante.
3. Selecciones «Autorizo / No autorizo» y arcadas no se detectan como selecciones.
4. Fechas segmentadas `__/__/__` no se pueden diligenciar.
5. Medición de firma en cuadros de texto sin línea (Exodoncia: −27×40; Aclaramiento: «área no vacía»): el algoritmo no modela estos diseños.
6. Pendientes de la fase anterior (no mezclados): capturas móviles 360/390, accesibilidad con axe de los mensajes de validación, nombre de profesional vacío en algunos borradores (no reproducido), acciones en documentos firmados, H-06 (mismo usuario propone y aprueba), PDF de Word para comparar.

## 6. Cambios que requieren aprobación del consultorio

Ampliar o redistribuir los espacios de firma en 11 documentos (Resinas, PPR, PTR, Coronas, Carillas, Pulpotomía, Anestesia, Pediátrico, Crónico, Aclaramiento, Exodoncia); resolver el solapamiento del bloque de firmas de Paciente Crónico y del recuadro del testigo de PPR; que el original de Historia no lleve firma ni identificación pre-impresa; cualquier edición de textos legales.

## 7. Propuesta de organización del catálogo (sin código nuevo)

**La arquitectura actual ya lo permite; no hacen falta entidades ni módulos nuevos.**

- `document_template.doc_class` ya admite `HISTORY_FORM`, `PROCEDURE_CONSENT`, `COMPLEMENTARY_AUTH`, `SPECIAL_PROFILE`, `OTHER`.
- `procedure_document_rule` ya relaciona **servicio → plantilla** con `level` (REQUIRED / RECOMMENDED / OPTIONAL) y `condition` (ANY / MINOR / SYSTEMIC_CONDITION), con índice único por servicio+plantilla+condición: **un servicio puede tener varios documentos**, y los perfiles «menor» y «condición sistémica» ya están contemplados. Las reglas se desactivan, no se borran.
- Versionado independiente, aprobación, emisión, evidencias SHA-256 y asociación al paciente ya existen por plantilla.

Mapeo propuesto (a confirmar por la clínica):

| Clase | Plantillas | Regla sugerida |
|---|---|---|
| `PROCEDURE_CONSENT` | Resinas, Conductos, Pulpotomía, Pulpectomía, Exodoncia, Ortodoncia, PPR, PTR, Coronas Fijas, Carillas, Aclaramiento | un consentimiento específico por servicio, nivel REQUIRED, condición ANY |
| `SPECIAL_PROFILE` | Paciente Pediátrico (condición MINOR), Paciente Crónico (SYSTEMIC_CONDITION) | además del específico, no en su lugar |
| `COMPLEMENTARY_AUTH` | Anestesia (si la clínica lo decide) | RECOMMENDED u OPTIONAL sobre los servicios con anestesia |
| `HISTORY_FORM` | Historia Odontológica (si se confirma como formulario) | decisión de la clínica |

**No se propone un consentimiento general** que sustituya los específicos. Si el consultorio quiere uno además, debe definir su texto y alcance; técnicamente sería una plantilla más con condición ANY. Un procedimiento puede tener también autorización adicional, formulario complementario y registro posterior (la tabla de control al final de cada formato hoy no tiene campos ni firma definidos en el sistema).

## 8. Pruebas realizadas y no realizadas

Realizadas: hash antes/después, inspección del ZIP (14 hashes completos), estructura y búsqueda de datos personales, conversión de los 10 nuevos con verificación de texto (todo el texto presente; las pocas palabras «faltantes» son concatenaciones de la extracción), carga de 10 borradores con análisis del importador, medición de firmas con el validador en las apariciones 1–4 de cada documento, y revisión visual de las páginas de firma de Pediátrico y Aclaramiento.

**No realizadas (y por qué):** ciclo de revisión → aprobación → firma presencial/remota → PDF final → asociación a historia → SHA-256 con estos formatos: exige aprobar la versión de prueba y no está autorizado. Ya está validado con la copia de Resinas. Tampoco se comparó contra Word ni se revisó en móvil, y no se vieron una a una todas las páginas de los 10 PDF (los renders están disponibles).

Evidencias (fuera de Git): `C:\Users\haper\Documents\Manual_Sonrisa\Documentos_Cierre\catalogo_completo\` (renders por página de los 10 PDF convertidos y hojas comparativas `_cmp_*.png`) y `…\inventario\`. Son las conversiones: no existe renderizado del original en Word. Ninguna captura contiene la pág. 2 de Historia.

## 9. Decisiones reservadas al consultorio

1. Qué documento es la historia clínica principal y cuáles son complementarios (Historia Odontológica vs. módulos estructurados).
2. Si la identificación del profesional puede ir pre-impresa.
3. Qué espacios de firma ampliar y cómo (11 documentos).
4. Qué firmantes corresponden a cada procedimiento (paciente, representante, odontólogo, testigo).
5. Si el testigo es obligatorio.
6. Qué textos legales se aprueban.
7. Formato definitivo de fecha.
8. Qué campos clínicos son obligatorios.
9. Qué plantillas quedan oficialmente aprobadas y activas.
10. Si se usa un consentimiento general además de los específicos.
11. Si Anestesia es independiente, complementaria u opcional.
12. Qué documentos adicionales entran al catálogo, y si las autorizaciones de registros/imágenes de Pediátrico y Crónico son parte del consentimiento o autorizaciones separadas.

## 10. Registros en `sonrisa_dev` (todos BORRADOR)

`VAL_INV_EXODONCIA`, `VAL_INV_ORTODONCIA` (mapa de referencia, 17 campos / 3 firmas), `VAL_INV_PPR`, `VAL_INV_ACLARAMIENTO`*, `VAL_INV_ANESTESIA`, `VAL_INV_CARILLAS`, `VAL_INV_CONDUCTOS`*, `VAL_INV_CORONAS_FIJAS`, `VAL_INV_PACIENTE_CRONICO`, `VAL_INV_PACIENTE_PEDIATRICO`*, `VAL_INV_PTR`, `VAL_INV_PULPECTOMIA`*, `VAL_INV_PULPOTOMIA`, más los borradores previos de Resinas (`VAL_RESINAS`, `VAL_RESINAS_AJ`; `AJ2/AJ3` desactivadas). Sin pacientes nuevos ni documentos emitidos en esta fase.

## 11. Git

Sin commits, push, merge, PR ni despliegues. Quedan sin seguimiento este informe y el informe de inventario anterior.
