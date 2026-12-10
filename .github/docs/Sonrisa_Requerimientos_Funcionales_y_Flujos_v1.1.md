# SONRISA
## Requerimientos funcionales y flujos — Versión 1.1 (borrador de trabajo)

**Estado:** borrador para validación del odontólogo responsable. No apto para producción.
**Fecha:** 10 de diciembre de 2026
**Base:** `Sonrisa_Requerimientos_Funcionales_y_Flujos_v1.0.md` (no se modifica).

> **Cómo leer este documento.** La v1.1 **extiende** la v1.0: los requisitos RF-001 a RF-050, los flujos FL-01 a FL-10 y los criterios CA-01 a CA-18 siguen vigentes salvo donde la sección 2 indique que se **amplían**. Aquí solo se documenta lo nuevo o modificado, para no duplicar contenido. Si se prefiere un archivo único autocontenido, la consolidación se hará al cerrar la v1.1 (ver pregunta P-00).
>
> **Alcance de este borrador.** Contiene (a) la parte **documental, de consentimientos y firma** (secciones 3 a 12), derivada de los 14 formatos Word del consultorio, y (b) el **módulo financiero y de órdenes de trabajo** (sección 13), derivado del análisis de la contabilidad (Anexo C). Ambos requieren validación del consultorio antes de diseñar.
>
> **Aviso clínico.** El texto clínico de los formatos es del consultorio. Este documento no lo modifica ni agrega afirmaciones médicas. Todo formato debe ser revisado y aprobado por el odontólogo responsable antes de usarse en producción.

---

## 1. Historial de cambios

| Versión | Fecha | Cambio |
|---|---|---|
| 1.0 | 10-dic-2026 | Documento base. |
| 1.1-borrador | 10-dic-2026 | Se incorpora el análisis de los 14 formatos Word: clasificación, campos, firmas múltiples, decisiones de autorización independientes, controles por sesión, versionado e integridad. |
| 1.1-borrador (finanzas) | 10-dic-2026 | Se incorpora el módulo financiero: catálogo y precios, órdenes de trabajo, pagos, gastos, laboratorios, caja, reportes, seguridad financiera, y el Anexo C con los hallazgos de la contabilidad. |

---

## 2. Relación con la v1.0

| Elemento v1.0 | Efecto en v1.1 |
|---|---|
| RF-031 a RF-034 (catálogo, versiones, asociación, PDF) | **Se amplían** con RF-051 a RF-062: carga de DOCX, campos, aprobación, reglas por servicio. |
| RF-035 a RF-038 (firmas y evidencia) | **Se amplían** con RF-063 a RF-070: múltiples participantes, testigo, estados parciales. |
| RF-040 (menores) | **Se amplía** con RF-071 a RF-072. |
| RF-020 a RF-024 (anamnesis, examen, odontograma) | La **HISTORIA ODONTOLÓGICA** se integra aquí, no como consentimiento (RF-073). |
| RF-009 (consentimiento de datos) | **Se mantiene separado** de las autorizaciones por ítem (RF-074 a RF-076). |
| RF-028 (evolución) | Los controles por sesión de los formatos se relacionan con la evolución (RF-077 a RF-079). |
| Sección 8.2 (estados de documento) | Se añade `PARCIALMENTE_FIRMADO` (sección 9). |
| Sección 17 (Anexo A) | Se sustituye por el inventario real (sección 3). |
| RF-005, RF-042, RF-043, RF-044 | **Se amplían** con el módulo financiero (sección 13): RF-083 a RF-135. |

Numeración nueva: **RF-051 a RF-082** (documental). **RF-083 a RF-135** (financiero). **FL-11 a FL-16** (documental) y **FL-17 a FL-24** (financiero). **CA-19 a CA-36** (documental) y **CA-37 a CA-57** (financiero).

---

## 3. Inventario y clasificación de los 14 documentos

Los 14 archivos no son del mismo tipo. La clasificación es **propuesta** y debe confirmarla el odontólogo (columna "Confirmar").

| # | Documento | Clase propuesta | Rol de firma detectado | Confirmar |
|---|---|---|---|---|
| 1 | HISTORIA ODONTOLÓGICA | **Formulario de historia clínica** (no es consentimiento) | Paciente o acudiente; el profesional aparece impreso al pie | Sí |
| 2 | TRATAMIENTO DE CONDUCTOS | Consentimiento específico de procedimiento | Paciente/representante, odontólogo, testigo opcional | No |
| 3 | PULPOTOMIA | Consentimiento específico de procedimiento | Paciente/representante, odontólogo, testigo opcional | No |
| 4 | PULPECTOMIA | Consentimiento específico de procedimiento | Paciente/representante, odontólogo, testigo opcional | No |
| 5 | PROTESIS PARCIAL REMOVIBLE | Consentimiento específico de procedimiento | Paciente/representante, odontólogo, testigo opcional | No |
| 6 | PROTESIS TOTAL REMOVIBLE | Consentimiento específico de procedimiento | Paciente/representante, odontólogo, testigo opcional | No |
| 7 | CORONA FIJAS | Consentimiento específico de procedimiento (coronas y prótesis fija) | Paciente/representante, odontólogo, testigo opcional | No |
| 8 | CARILLAS ESTETICAS | Consentimiento específico de procedimiento | Paciente/representante, odontólogo, testigo opcional | No |
| 9 | ACLARAMIENTO | Consentimiento específico de procedimiento | Paciente/representante, odontólogo, testigo opcional | No |
| 10 | EXODONCIA | Consentimiento específico de procedimiento | Paciente/representante, odontólogo, testigo opcional | No |
| 11 | ORTODONCIA | Consentimiento específico de procedimiento | Paciente/representante, **ortodoncista**, testigo opcional | Sí (¿quién firma?) |
| 12 | ANESTESIA | **Autorización complementaria** transversal a varios procedimientos | Paciente/representante, odontólogo, testigo opcional | Sí |
| 13 | PACIENTE CRONICO | **Documento compuesto**: condición sistémica + consentimiento + dos autorizaciones independientes | Paciente/representante, odontólogo, testigo opcional | Sí |
| 14 | PACIENTE PEDIATRICO | **Documento de menor**: representante legal + atención integral + dos autorizaciones independientes | Padre/madre/representante, odontólogo, testigo opcional | Sí |

Resumen: 1 formulario de historia, 10 consentimientos de procedimiento, 1 autorización complementaria, 2 documentos compuestos o de perfil especial.

**Observaciones del análisis (hechos detectados en los archivos):**
- Los 14 tienen marca/logo (una imagen) y encabezados o pies propios. HISTORIA ODONTOLÓGICA contiene 3 imágenes; su sección "ODONTOGRAMA CLÍNICO" no tiene texto, probablemente es un gráfico. Debe confirmarse.
- Los consentimientos de procedimiento comparten una estructura común (paciente, odontólogo, procedimiento, descripción, protocolo, beneficios, limitaciones, riesgos, alternativas, declaración, firmas), pero **cada uno tiene secciones propias**. No son intercambiables.
- Los documentos se **solapan** en la práctica: un tratamiento pediátrico puede requerir PEDIÁTRICO + PULPOTOMÍA + ANESTESIA a la vez. Esto exige un *conjunto documental* por tratamiento (RF-058).
- 11 formatos incluyen una tabla de controles por sesión. HISTORIA ODONTOLÓGICA y ACLARAMIENTO no la tienen. PULPECTOMIA no muestra tabla de sesiones, pero sí una sección OBSERVACIONES (verificar visualmente).

---

## 4. Matriz documento ↔ campos dinámicos

Leyenda: ● campo presente · ○ no detectado. "Comunes" son los campos que se repiten casi igual; no se asume que todos los formatos los compartan.

### 4.1 Campos comunes

| Campo | Fuente en Sonrisa | Presente en |
|---|---|---|
| Número de historia clínica | Expediente (RF-019) | 13 de 14 (no en HISTORIA ODONTOLÓGICA, que **es** la historia) |
| Fecha del documento | Fecha de emisión | 14 de 14 (en HISTORIA como "Fecha") |
| Nombre completo, documento | Paciente (RF-006) | 14 de 14 |
| Edad | Calculada desde fecha de nacimiento | 13 de 14 (HISTORIA lo pide además de fecha de nacimiento) |
| Teléfono | Paciente | 14 de 14 (en HISTORIA junto con dirección) |
| Odontólogo: nombre | Profesional (RF-004) | 13 de 14 (en HISTORIA solo en el pie de firma) |
| Odontólogo: registro profesional | Profesional | 13 de 14 |

### 4.2 Campos específicos por documento

| Documento | Campos propios detectados |
|---|---|
| HISTORIA ODONTOLÓGICA | Fecha de nacimiento, dirección, ocupación, motivo de consulta, enfermedad actual, condiciones médicas (tabla SÍ/NO), semanas de gestación, medicamentos actuales, antecedentes odontológicos, examen físico (ATM, ganglios/tejidos blandos, periodonto, con observación), odontograma inicial, diagnóstico principal, plan de tratamiento |
| TRATAMIENTO DE CONDUCTOS | Arcada (superior/inferior), cuadrante, diente, diagnóstico pulpar, diagnóstico periapical, hallazgos radiográficos |
| PULPOTOMIA | Arcada, cuadrante, diente, diagnóstico pulpar, diagnóstico periapical, hallazgos radiográficos |
| PULPECTOMIA | Cuadrante, arcada, diente, diagnóstico pulpar, hallazgos radiográficos, diagnóstico periapical; observaciones |
| EXODONCIA | Arcada, cuadrante, diente(s), diagnóstico clínico, diagnóstico radiográfico, motivo de la exodoncia |
| PROTESIS PARCIAL REMOVIBLE | Tipo (superior/inferior/bimaxilar), clasificación del edentulismo, dientes pilares, dientes ausentes a reemplazar, diagnóstico clínico |
| PROTESIS TOTAL REMOVIBLE | Tipo (superior/inferior/bimaxilar), diagnóstico, condición de rebordes alveolares, observaciones clínicas |
| CORONA FIJAS | Tipo (unitaria/múltiple/puente/rehabilitación fija), dientes pilares, dientes a rehabilitar, diagnóstico clínico, diagnóstico radiográfico |
| CARILLAS ESTETICAS | Material (opciones + "otro"), dientes a intervenir, diagnóstico clínico, objetivo estético principal |
| ACLARAMIENTO | Tipo de aclaramiento, dientes a tratar, color inicial registrado, objetivo estético planteado |
| ANESTESIA | Tratamiento odontológico asociado, diente(s) o zona(s), tipo de anestesia prevista |
| ORTODONCIA | Especialidad del profesional, tipo de tratamiento (opciones + "otro"), diagnóstico ortodóncico, clase esquelética, clase molar, dientes comprometidos, tiempo estimado |
| PACIENTE CRONICO | Dirección, condiciones sistémicas marcables, procedimiento odontológico (opciones + "otro"), diente(s) o zona(s), decisión de interconsulta, decisión de registros clínicos |
| PACIENTE PEDIATRICO | Fecha de nacimiento, sexo, EPS/seguro; representante: nombre, documento, parentesco, teléfono, dirección; motivo de atención, diagnóstico clínico, procedimientos autorizados (marcables), decisiones de registros y de uso académico |

### 4.3 Hallazgos sobre los campos

1. **Tipos distintos:** texto libre, selección única (arcada), selección múltiple (procedimientos, condiciones), SÍ/NO por fila, fecha, y decisión AUTORIZO/NO AUTORIZO.
2. **Origen mixto:** unos datos vienen del sistema (paciente, profesional), otros del criterio clínico (diagnósticos, hallazgos) y deben digitarse o seleccionarse por el odontólogo. Los campos clínicos **nunca se autocompletan con inferencias**.
3. **Duplicidad con la historia clínica:** diente, diagnóstico y hallazgos ya existen en odontograma, diagnóstico y plan (RF-024 a RF-027). El documento debe **tomar una instantánea** de esos datos; no son una segunda fuente de verdad.
4. **Opciones marcables:** las listas de procedimientos, materiales y condiciones se conservan tal como las define el formato; no se reinterpretan.

---

## 5. Matriz procedimiento ↔ documento

Propuesta inicial. El odontólogo debe aprobarla y puede modificarla (RF-057). Solo se relacionan formatos entregados; no se inventan formatos para los demás servicios del catálogo.

| Servicio v1.0 (§0.2) | Documento principal | Complementos posibles | Notas |
|---|---|---|---|
| Prótesis removible | PROTESIS PARCIAL REMOVIBLE o PROTESIS TOTAL REMOVIBLE | — | Se elige según el tratamiento planificado. |
| Prótesis fija | CORONA FIJAS | ANESTESIA | Incluye coronas y puentes según el formato. |
| Resinas | **Sin formato entregado** | ANESTESIA | Pendiente (P-05). |
| Aclaramiento | ACLARAMIENTO | — | Sin tabla de sesiones. |
| Extracciones | EXODONCIA | ANESTESIA | El formato dice "exodoncia simple"; confirmar cobertura de las no simples (P-06). |
| Limpiezas | **Sin formato entregado** | — | Pendiente (P-05). |
| (no catalogado) Endodoncia | TRATAMIENTO DE CONDUCTOS, PULPOTOMIA o PULPECTOMIA | ANESTESIA | Estos tres servicios no están en el catálogo v1.0 (P-07). |
| (no catalogado) Carillas | CARILLAS ESTETICAS | ANESTESIA | Ídem. |
| (no catalogado) Ortodoncia | ORTODONCIA | — | Ídem; ver RF-079. |
| Cualquiera, según perfil | HISTORIA ODONTOLÓGICA | — | Primera atención (RF-073). |
| Cualquiera, **paciente menor** | PACIENTE PEDIATRICO | Documento del procedimiento + ANESTESIA | Regla por edad (RF-058). |
| Cualquiera, **condición sistémica** | PACIENTE CRONICO | Documento del procedimiento | Regla por perfil clínico (RF-058). |

---

## 6. Requerimientos funcionales nuevos — biblioteca documental

Prioridades como en la v1.0: P0 indispensable para producción, P1 importante, P2 deseable.

| ID | Área | Requerimiento | Prio. |
|---|---|---|---|
| RF-051 | Carga de DOCX | Permitir cargar un formato en DOCX como **archivo original**. El sistema conserva el archivo sin alterarlo y registra su SHA-256, nombre, fecha y usuario. | P0 |
| RF-052 | Consulta del original | Permitir consultar y descargar el DOCX original de cualquier versión de plantilla, con permiso. | P0 |
| RF-053 | Clasificación | Clasificar cada plantilla en una clase: formulario de historia, consentimiento de procedimiento, autorización complementaria, documento de menor u otro. La clasificación no se asigna automáticamente. | P0 |
| RF-054 | Definición de campos | Para cada versión de plantilla, definir campos dinámicos con clave, etiqueta, tipo (texto, fecha, selección única/múltiple, SÍ/NO, decisión), obligatoriedad y origen (paciente, profesional, historia clínica, digitación manual). | P0 |
| RF-055 | Texto inmutable | El texto clínico aprobado de una versión no puede editarse desde la aplicación. Cambiarlo exige cargar una **nueva versión**. Solo los campos dinámicos son editables al emitir un documento. | P0 |
| RF-056 | Aprobación | Una versión de plantilla solo pasa a `VIGENTE` tras aprobación explícita del odontólogo responsable (usuario, fecha, versión). Sin aprobación no puede emitirse ni firmarse. | P0 |
| RF-057 | Asociación a servicios | Asociar una plantilla a uno o varios servicios y definir si es **obligatoria**, **recomendada** u **opcional** para ese servicio. Solo el administrador u odontólogo modifican la matriz. | P0 |
| RF-058 | Reglas por perfil | Permitir reglas de requerimiento por condición del paciente (por ejemplo, menor de edad, condición sistémica registrada). Un tratamiento puede requerir **varios documentos** a la vez (conjunto documental). | P0 |
| RF-059 | Activación | Activar y desactivar plantillas y versiones sin afectar documentos ya emitidos. Una versión desactivada no se ofrece, pero sigue consultable. | P0 |
| RF-060 | Vigencia | Registrar código, versión, fecha de aprobación y vigencia de cada versión. | P1 |
| RF-061 | Vista previa | Mostrar el documento completo, con los campos ya completados, **antes** de solicitar la firma. | P0 |
| RF-062 | Fidelidad del PDF | El PDF generado debe reproducir fielmente el contenido y el orden del formato aprobado (texto, marca, tablas, casillas). Ver riesgo R-02. | P0 |

## 7. Requerimientos nuevos — firma, participantes y evidencia

| ID | Área | Requerimiento | Prio. |
|---|---|---|---|
| RF-063 | Participantes | Cada documento emitido define sus **participantes** con rol: paciente, representante legal, odontólogo tratante, ortodoncista, testigo (opcional). Cada rol indica si su firma es obligatoria. | P0 |
| RF-064 | Firma múltiple | Un documento admite firmas de varios participantes en orden o en paralelo. Cada firma es un evento independiente con identidad, fecha/hora y vínculo a la versión exacta del documento. | P0 |
| RF-065 | Estado parcial | Mientras falten firmas obligatorias, el documento queda `PARCIALMENTE_FIRMADO`. Solo pasa a `FIRMADO` cuando están todas. Un documento parcial no habilita el procedimiento si la regla lo exige. | P0 |
| RF-066 | Modalidades | Cada participante puede firmar de forma presencial (tableta o celular del consultorio) o remota (enlace seguro), de forma independiente. | P0 |
| RF-067 | Firma no suficiente | La imagen del trazo no se considera por sí sola evidencia del proceso. La evidencia incluye: identidad del firmante, autenticación, lectura del documento completo, aceptación expresa, fecha/hora, versión y SHA-256. | P0 |
| RF-068 | Enlace remoto | El enlace remoto: token impredecible, un solo uso o uso controlado, expiración configurable, límite de intentos, verificación del firmante (OTP u otro método apropiado al riesgo) y **no se reutiliza**. No existen enlaces públicos permanentes. | P0 |
| RF-069 | Aceptación expresa | La aceptación requiere una acción afirmativa del firmante por cada declaración que el formato exija, sin casillas premarcadas. | P0 |
| RF-070 | Eventos | Registrar los eventos de creación, envío, visualización, aceptación, firma, rechazo, expiración y anulación de cada documento. | P0 |
| RF-071 | Representante legal | Si el paciente es menor o no puede firmar, exigir el registro del representante (nombre, documento, parentesco, contacto) **antes** de emitir el documento y firmar a su nombre. | P0 |
| RF-072 | Menor como paciente | El documento identifica al menor como paciente y al representante como firmante. El formato PACIENTE PEDIATRICO exige además datos del menor (fecha de nacimiento, sexo, EPS/seguro). | P0 |

## 8. Requerimientos nuevos — historia, autorizaciones y sesiones

| ID | Área | Requerimiento | Prio. |
|---|---|---|---|
| RF-073 | Historia odontológica | El formato HISTORIA ODONTOLÓGICA **alimenta y se alimenta de** la historia clínica (RF-019 a RF-026). Sus datos (motivo, enfermedad actual, condiciones médicas, medicamentos, examen, diagnóstico, plan) se guardan como registros estructurados. La firma del paciente o acudiente genera un documento firmado inmutable; no sustituye la historia. | P0 |
| RF-074 | Autorizaciones por ítem | Las decisiones AUTORIZO / NO AUTORIZO de un formato se guardan como **registros independientes**, uno por decisión, con alcance, fecha, firmante y documento de origen. Una decisión no depende de otra. | P0 |
| RF-075 | No mezclar | Las decisiones siguientes son siempre independientes entre sí: atención / procedimiento, interconsulta con médico tratante, registros clínicos (fotografías, modelos, radiografías, escaneo, CBCT), uso académico, científico y docente de imágenes. Negar una no impide ejecutar las demás ni se presenta como pre-seleccionada. | P0 |
| RF-076 | Revocación | Una decisión se puede revocar o cambiar solo creando un **nuevo registro** que la sustituya, con fecha, firmante y motivo. El histórico se conserva. *(Propuesta; confirmar con el odontólogo y el asesor legal, P-12.)* | P1 |
| RF-077 | Controles por sesión | Los formatos con tabla FECHA / PROCEDIMIENTO / DIENTE / FIRMA PACIENTE se trasladan a **registros de control por sesión** asociados al documento y al tratamiento. Cada registro: fecha, procedimiento, diente, profesional, paciente. | P0 |
| RF-078 | Firma de sesión | La firma por sesión no se sustituye por una firma genérica. El nivel de evidencia exigido a cada firma de sesión (trazo con registro del evento, o evidencia completa) lo define el odontólogo (P-10). Hasta entonces se registra trazo, usuario, fecha/hora y dispositivo. | P0 |
| RF-079 | Ortodoncia | En ORTODONCIA la tabla de sesiones usa ALAMBRE en lugar de DIENTE. El control de sesión admite una columna variable por plantilla. La información de ortodoncia se trata como **clínica** y con permisos clínicos, no como financiera. | P0 |
| RF-080 | Relación con evolución | Cada control de sesión se vincula a la nota de evolución (RF-028) y al procedimiento ejecutado (RF-041). No la reemplaza. | P1 |
| RF-081 | Corrección de sesión | Un control de sesión cerrado no se edita: se corrige con adenda trazable (RF-029). | P0 |
| RF-082 | Consulta | Consultar desde la ficha del paciente todos sus documentos: estado, versión, participantes, decisiones, controles de sesión y archivos (original, PDF final). Según rol. | P0 |

> RF-083 en adelante corresponden al módulo financiero (sección 13).

## 9. Estados de documento (amplía la sección 8.2 de la v1.0)

Se añaden dos estados. Los demás no cambian.

| Estado | Regla |
|---|---|
| `PARCIALMENTE_FIRMADO` | Hay al menos una firma, pero faltan firmas obligatorias. Contenido congelado. Cada firma ya hecha es inmutable. |
| `SUPERADO` | Existe una versión posterior emitida para el mismo propósito. El documento se conserva y no se firma. |

**Transiciones permitidas** (las no listadas están prohibidas):

`BORRADOR → PENDIENTE_FIRMA → (ENVIADO) → (VISTO) → PARCIALMENTE_FIRMADO → FIRMADO`
`PENDIENTE_FIRMA / ENVIADO / VISTO / PARCIALMENTE_FIRMADO → RECHAZADO | EXPIRADO | ANULADO`
`PENDIENTE_FIRMA / PARCIALMENTE_FIRMADO → SUPERADO`
`FIRMADO → ANULADO` solo con permiso, motivo y registro; nunca se elimina ni se edita.

Estado de **versión de plantilla**: `BORRADOR → EN_REVISION → VIGENTE → INACTIVA`. Solo `VIGENTE` se emite.

## 10. Flujos nuevos y modificados

### FL-11. Incorporación y aprobación de una plantilla
1. El administrador carga el DOCX original (RF-051); el sistema calcula y guarda el SHA-256.
2. Se clasifica la plantilla (RF-053) y se definen sus campos (RF-054).
3. Se asocia a servicios y reglas (RF-057, RF-058).
4. El odontólogo revisa una vista previa generada con datos ficticios y **aprueba** o rechaza (RF-056).
5. Solo si se aprueba pasa a `VIGENTE`. Se audita todo el proceso.
6. Una nueva versión no modifica documentos ya emitidos (CA-09).

### FL-12. Emisión de un conjunto documental
1. Al seleccionar un tratamiento del plan, el sistema propone los documentos según la matriz (RF-057, RF-058). El profesional ajusta.
2. El sistema toma una **instantánea** de los datos del paciente, del profesional y de los campos clínicos aprobados por el profesional.
3. Los campos clínicos pendientes los completa el odontólogo; no se autocompletan.
4. Se genera la vista previa (RF-061). El documento queda en `PENDIENTE_FIRMA` y su contenido se congela.

### FL-13. Firma de varios participantes (modifica FL-06 y FL-07)
1. Se determinan los participantes y su obligatoriedad (RF-063).
2. Cada uno firma presencial o remotamente (RF-066). Antes de firmar, ve el documento completo.
3. Cada firma registra evidencia (RF-067) y actualiza el estado a `PARCIALMENTE_FIRMADO` o `FIRMADO` (RF-065).
4. Al completarse, se genera el **PDF final**, se calcula su SHA-256 y se conserva junto con el original (sección 11).
5. Si un participante rechaza, se conserva la evidencia del rechazo y el documento queda `RECHAZADO`.

### FL-14. Paciente menor o con representante (modifica FL-06/07)
1. Antes de emitir, el sistema exige datos del representante y su parentesco (RF-071).
2. El PDF identifica a ambos. Firma el representante; el odontólogo firma como profesional.
3. Las autorizaciones de imágenes y de uso académico se presentan **por separado** (RF-075), sin preselección.
4. Si el menor llega sin representante, el documento no puede completarse y se avisa en recepción.

### FL-15. Autorizaciones independientes
1. Cada decisión del formato se muestra como una pregunta propia: "AUTORIZO" / "NO AUTORIZO".
2. Se guarda una decisión por pregunta (RF-074). Dejar una sin responder bloquea la firma si el formato la exige.
3. En la ficha del paciente se ven las decisiones vigentes, su fecha y su origen. Una revocación crea un registro nuevo (RF-076).

### FL-16. Controles por sesión
1. Al ejecutar el procedimiento, el profesional abre el control de sesión del documento.
2. Registra fecha, procedimiento y diente (o alambre) (RF-077, RF-079).
3. El paciente firma la sesión conforme a la definición pendiente (RF-078, P-10).
4. Se enlaza con la evolución (RF-080). Correcciones solo por adenda.

## 11. Conservación e integridad

| Elemento | Regla |
|---|---|
| Plantilla original | DOCX conservado sin cambios por versión; SHA-256 registrado. |
| Versión usada | Cada documento emitido referencia la versión exacta de plantilla. |
| Documento firmado | **Nunca se sobrescribe.** Las correcciones se hacen con un nuevo documento o adenda. |
| PDF final | Se genera una copia final en PDF al completarse las firmas; se calcula y guarda su SHA-256. |
| Archivos conservados | Original DOCX, PDF emitido sin firmar, PDF final firmado, evidencias de firma. |
| Eventos | Creación, visualización, aceptación y firma, con usuario o firmante, fecha/hora UTC y contexto técnico mínimo. |
| Acceso | Permisos validados en backend; almacenamiento privado; descargas mediante enlaces temporales y auditadas. |
| Enlaces | Sin enlaces públicos permanentes. |
| Verificación | Una función de verificación recalcula el hash y confirma que el PDF coincide con el registrado. |

## 12. Modelo de datos conceptual (cambios respecto a la sección 9 de la v1.0)

No se duplican entidades existentes. `DocumentTemplate`, `TemplateVersion`, `PatientDocument`, `SignatureEvidence`, `StoredFile`, `PatientRepresentative`, `TreatmentPlan/TreatmentItem` y `AuditEvent` **se mantienen y se amplían**.

| Entidad | Estado | Responsabilidad |
|---|---|---|
| TemplateVersion | Amplía | Clase, archivo DOCX original, SHA-256, estado, aprobación (usuario/fecha), vigencia. |
| TemplateField | **Nueva** | Campo dinámico: clave, etiqueta, tipo, obligatoriedad, origen, opciones. |
| ProcedureDocumentRule | **Nueva** | Relaciona servicio con plantilla; nivel (obligatoria/recomendada/opcional) y condición (edad, perfil). |
| PatientDocument | Amplía | Versión usada, estado, **instantánea de valores de campos**, conjunto documental. |
| DocumentParticipant | **Nueva** | Rol, persona (paciente, representante, profesional, testigo), obligatoriedad, estado, orden. |
| SignatureEvidence | Amplía | Se asocia a un `DocumentParticipant`; método, autenticación, aceptación, SHA-256, instante. |
| AuthorizationDecision | **Nueva** | Una decisión AUTORIZO/NO AUTORIZO: clave, alcance, documento de origen, firmante, vigencia, sustituye a. |
| SessionControlEntry | **Nueva** | Fecha, procedimiento, diente o alambre, profesional, firma de sesión; vinculada al documento, plan y evolución. |
| DocumentEvent | **Nueva** | Eventos de ciclo de vida del documento (vista, envío, aceptación, rechazo…). |
| PrivacyConsent | **Se mantiene** | Solo tratamiento de datos personales (RF-009). **No** se reutiliza para autorizaciones por ítem, que tienen otro alcance y revocación. |

**Reglas de integridad:** una decisión nunca se actualiza, se sustituye; un documento `FIRMADO` no tiene operaciones de escritura sobre sus campos; la instantánea de campos se guarda en el documento, no se recalcula; un participante firma una sola vez por documento; el hash del PDF final es obligatorio para el estado `FIRMADO`.

**Separación de ámbitos:** historia clínica (clínico) · documentos y consentimientos (legal/documental) · transacciones financieras (sección 13). Ninguno sobrescribe a otro.

## 13. Módulo financiero y órdenes de trabajo

Esta sección se basa en el análisis estructural de la contabilidad del consultorio (resumido, sin datos personales, en el **Anexo C**). Donde la contabilidad no permite saber una regla, se marca como decisión pendiente (sección 17); no se inventa.

### 13.1 Principios

- **Vender no es cobrar.** El valor acordado de un trabajo, el dinero recibido, los gastos y los costos de laboratorio son conceptos distintos y se registran por separado. Una venta nunca se considera dinero recibido.
- **Todo movimiento de dinero es un registro independiente e inmutable.** Se corrige con una reversión trazable, nunca con una edición silenciosa.
- **Costo de laboratorio ≠ precio al paciente.** Viven en entidades distintas y con permisos distintos.
- **Historia clínica, orden de trabajo y transacciones financieras están separadas.** Una orden de trabajo no reemplaza la historia clínica; los procedimientos realizados siguen registrándose en ella (RF-041).
- **No se muestra lo que no se puede calcular.** Si faltan costos, el sistema lo dice; no presenta utilidades parciales como definitivas.
- Moneda: pesos colombianos (COP), con tipo decimal exacto; nunca coma flotante (RF-135).

### 13.2 Catálogo de servicios y precios

| ID | Requerimiento | Prio. |
|---|---|---|
| RF-083 | Crear, editar y desactivar servicios con **categoría** configurable (por ejemplo prótesis, endodoncia, ortodoncia, cirugía, estética, preventiva). Amplía RF-005. Un servicio desactivado no se borra. | P0 |
| RF-084 | Separar **precio al paciente** (en el servicio) de **costo de laboratorio** (en el laboratorio, RF-114). Un servicio puede tener varios costos según laboratorio. | P0 |
| RF-085 | Cada servicio tiene un **tipo de precio**: fijo, "desde" (mínimo), por unidad, por sesión o variable. El sistema no trata un precio "desde" como definitivo. | P0 |
| RF-086 | Mantener **historial de cambios de tarifa** (valor anterior, nuevo, fecha de vigencia, usuario, motivo). Cambiar una tarifa no altera órdenes ya creadas. | P0 |
| RF-087 | Permitir un **precio personalizado por tratamiento u orden** (descuento o ajuste), con motivo y usuario; no modifica la tarifa del catálogo. | P0 |
| RF-088 | Las tarifas cargadas a partir de la contabilidad nacen en estado `PENDIENTE_VALIDACION`. **No pueden usarse en una orden** hasta que el odontólogo las apruebe una a una. | P0 |
| RF-089 | Conservar el vínculo servicio ↔ documentos clínicos asociados (sección 5) sin mezclar su gestión con la financiera. | P1 |

### 13.3 Órdenes de trabajo

| ID | Requerimiento | Prio. |
|---|---|---|
| RF-090 | Crear una **orden de trabajo** para un trabajo odontológico que requiere seguimiento. Campos: identificador, paciente, tratamiento/procedimiento, descripción, valor acordado, laboratorio (si aplica), fechas, estado, observaciones. | P0 |
| RF-091 | Identificador único: consecutivo legible para el consultorio más identificador interno no secuencial (como en v1.0 §9.1). No se reutiliza. | P0 |
| RF-092 | Estados y transiciones **controladas** (tabla 13.3.1). Una transición no permitida se rechaza. Todo cambio de estado registra usuario, fecha/hora y motivo. | P0 |
| RF-093 | Registrar las fechas: toma de impresión, envío al laboratorio, recepción, entrega prevista y entrega real, **como fechas reales**, no como texto. | P0 |
| RF-094 | La orden se vincula al plan de tratamiento y al ítem correspondiente (RF-027). Una orden puede tener **varios ítems** con valor propio, porque un mismo trabajo puede combinar procedimientos. | P0 |
| RF-095 | El **valor acordado** puede ajustarse solo por usuario autorizado, con motivo, y queda en historial. Nunca se sobreescribe. | P0 |
| RF-096 | Cancelar una orden exige motivo. Si ya hay pagos, el sistema obliga a decidir su tratamiento (reembolso, saldo a favor, retención) por un usuario autorizado; no los elimina. | P0 |
| RF-097 | Registrar la entrega: fecha real, quién recibe, quién entrega. Si hay saldo pendiente, el sistema lo advierte; si el consultorio lo decide, puede exigir autorización (P-26). | P0 |
| RF-098 | Registrar eventos y observaciones de la orden como bitácora inmutable (trazabilidad). | P1 |

#### 13.3.1 Estados de la orden y transiciones

| Estado | Significado | Transiciones permitidas |
|---|---|---|
| `CREADA` | Orden registrada y valor acordado definido. | `PENDIENTE_IMPRESION`, `LISTA_PARA_ENTREGA` (sin laboratorio ni impresión), `CANCELADA` |
| `PENDIENTE_IMPRESION` | Falta tomar impresión. | `IMPRESION_REALIZADA`, `CANCELADA` |
| `IMPRESION_REALIZADA` | Impresión tomada. | `EN_LABORATORIO`, `LISTA_PARA_ENTREGA` (trabajo interno), `CANCELADA` |
| `EN_LABORATORIO` | Enviado al laboratorio (fecha de envío obligatoria). | `RECIBIDA_LABORATORIO`, `CANCELADA` |
| `RECIBIDA_LABORATORIO` | Recibido del laboratorio (fecha de recepción obligatoria). | `LISTA_PARA_ENTREGA`, `EN_LABORATORIO` (reenvío por ajuste), `CANCELADA` |
| `LISTA_PARA_ENTREGA` | Disponible para entregar. | `ENTREGADA`, `CANCELADA` |
| `ENTREGADA` | **Final.** Fecha real y receptor registrados. | Ninguna. |
| `CANCELADA` | **Final.** Motivo y usuario registrados. | Ninguna. |

Estados finales: `ENTREGADA` y `CANCELADA`. Una orden entregada que requiera corrección se corrige con adenda; no se reabre. Los estados son propuestos y deben validarse con el consultorio (P-29).

### 13.4 Abonos y pagos

| ID | Requerimiento | Prio. |
|---|---|---|
| RF-099 | Cada pago es un **movimiento independiente** (`Payment`). Nunca se guarda como texto ni como lista dentro de otro campo. | P0 |
| RF-100 | Campos: paciente, orden o plan asociado, fecha y hora, valor, medio de pago, usuario responsable, número de comprobante (si aplica) y estado del movimiento. | P0 |
| RF-101 | Permitir múltiples abonos y pagos parciales sobre una misma orden. | P0 |
| RF-102 | **Saldo pendiente** = valor acordado vigente − suma de pagos confirmados no reversados (fórmula 13.9). Se calcula en servidor, de forma transaccional. | P0 |
| RF-103 | Un pago registrado **no se edita ni se elimina.** Se corrige con una **reversión** (movimiento inverso enlazado) o **anulación**, con motivo, usuario y fecha. El original permanece visible. | P0 |
| RF-104 | **Idempotencia:** cada solicitud de pago lleva una clave única; reenviarla (doble clic, reintento de red) no crea un segundo pago. Se advierte además de posibles duplicados (mismo paciente, valor y medio en una ventana corta). | P0 |
| RF-105 | Emitir comprobante interno del pago, con numeración propia. La emisión de factura electrónica **no** está en este alcance y requiere validación con el contador (P-33). | P1 |
| RF-106 | Consultar el historial de pagos por paciente, orden y período, según rol. | P0 |
| RF-107 | Un pago no puede superar el saldo de la orden, salvo que el consultorio habilite "saldo a favor" (P-27), que se registra como crédito explícito. | P0 |

### 13.5 Gastos

| ID | Requerimiento | Prio. |
|---|---|---|
| RF-108 | Registrar gastos: fecha, concepto, categoría, valor, medio de pago, responsable y soporte documental cuando corresponda. Amplía RF-043. | P1 |
| RF-109 | Categorías configurables: materiales, gastos operativos, servicios, pagos a laboratorios y otras. Los pagos a laboratorio se registran por su propio módulo (RF-115) y no se duplican como gasto manual. | P1 |
| RF-110 | Adjuntar soporte (imagen o PDF) en almacenamiento privado. | P2 |
| RF-111 | Un gasto no se edita silenciosamente: se anula con motivo o se corrige con trazabilidad. | P1 |

### 13.6 Laboratorios y costos de laboratorio

| ID | Requerimiento | Prio. |
|---|---|---|
| RF-112 | Registrar **laboratorios o proveedores**: nombre, contacto, estado. | P1 |
| RF-113 | Asociar una orden (o ítem) a un laboratorio. | P1 |
| RF-114 | Registrar el **costo de laboratorio por trabajo**. Puede partir de una tarifa de referencia del laboratorio, pero el costo real de cada trabajo se confirma o ajusta. El costo **no es visible** para roles sin permiso y nunca se mezcla con el precio al paciente. | P1 |
| RF-115 | Registrar **pagos al laboratorio** (parciales o totales), por trabajo o por corte, y consultar el **saldo pendiente con cada laboratorio**. | P1 |
| RF-116 | Consultar trabajos enviados, recibidos y entregados por laboratorio y por período. | P1 |

### 13.7 Caja y movimientos financieros

| ID | Requerimiento | Prio. |
|---|---|---|
| RF-117 | Mantener un **libro de movimientos de caja** (`CashMovement`) con entradas y salidas. Cada pago de paciente, gasto y pago a laboratorio genera su movimiento **dentro de la misma transacción**. Los ajustes manuales exigen permiso y motivo. | P1 |
| RF-118 | Separar en la consulta: valor acordado, dinero recibido, gastos pagados, costos de laboratorio, saldos de pacientes y pagos pendientes a proveedores. | P0 |
| RF-119 | **Cierre diario** de caja: movimientos del día, saldo esperado por medio de pago, valor contado (efectivo), diferencia, responsable. El cierre queda inmutable; reabrirlo exige permiso y motivo. | P1 |
| RF-120 | Las diferencias de cierre se registran como movimiento de ajuste trazable, nunca modificando movimientos originales. | P1 |
| RF-121 | Ninguna venta ni orden genera por sí sola un ingreso de caja. | P0 |

### 13.8 Reportes

| ID | Requerimiento | Prio. |
|---|---|---|
| RF-122 | Disponer de los **9 reportes** de la tabla 13.8.1, con filtros por período y permisos por rol. | P1 |
| RF-123 | Diferenciar **margen directo** de **utilidad neta** (fórmulas en 13.9). | P0 |
| RF-124 | Mostrar explícitamente cuando un cálculo está **incompleto** (por ejemplo, trabajos sin costo de laboratorio registrado) y cuántos registros faltan. | P0 |
| RF-125 | La utilidad neta solo se presenta para períodos que el administrador marque como **completos** tras confirmar que todos los costos y gastos fueron registrados (RF-134). | P0 |
| RF-126 | **Exportación controlada:** requiere permiso, se audita (quién, qué, cuándo, filtros), genera archivo con enlace temporal y excluye por defecto datos clínicos. Los reportes con datos de pacientes (cartera) exigen permiso adicional. | P1 |

#### 13.8.1 Reportes

| # | Reporte | Contenido y regla |
|---|---|---|
| 1 | Ingresos por período | Dinero efectivamente recibido (pagos confirmados menos reversiones), por día/mes. No incluye valor acordado no cobrado. |
| 2 | Pagos por medio de pago | Totales por medio y período. |
| 3 | Cartera de pacientes | Saldos pendientes por paciente y orden, con antigüedad. Contiene datos personales: permiso restringido. |
| 4 | Órdenes pendientes | Órdenes no finales, por estado y antigüedad. |
| 5 | Enviados a laboratorio | Trabajos en laboratorio, fecha de envío, laboratorio, días transcurridos. |
| 6 | Costos y pagos de laboratorio | Costo registrado, pagado y saldo por laboratorio y período. |
| 7 | Gastos por categoría | Totales por categoría y período. |
| 8 | Rentabilidad por trabajo | Margen directo por orden (13.9). Marca "incompleto" si falta el costo. |
| 9 | Resumen de caja diario y mensual | Entradas, salidas y saldo por medio; cierres y diferencias. |

### 13.9 Fórmulas

| Concepto | Fórmula |
|---|---|
| Valor acordado vigente | Valor inicial ± ajustes autorizados (RF-095). |
| Total pagado | Σ pagos `CONFIRMADO` − Σ reversiones asociadas. |
| **Saldo pendiente** | Valor acordado vigente − Total pagado. |
| **Margen directo (devengado)** | Valor acordado vigente − costo de laboratorio registrado del trabajo. |
| **Margen directo de caja** | Total pagado − costo de laboratorio pagado. |
| **Utilidad neta del período** | Ingresos cobrados − costos directos − gastos del período. **Solo si el período está marcado completo.** |

El margen directo **no incluye** gastos generales. Si el costo de laboratorio del trabajo no existe, el margen se muestra como "incompleto" y no como cifra.

### 13.10 Seguridad, integridad y auditoría financiera

| ID | Requerimiento | Prio. |
|---|---|---|
| RF-127 | **Roles:** el odontólogo/administrador ve todo; el auxiliar puede registrar pagos y consultar saldos de pacientes, pero **no** reversa/anula pagos, no ve costos de laboratorio, utilidades ni exporta. Validado en backend (P-28). | P0 |
| RF-128 | **Auditoría** de toda operación financiera: creación, reversión, anulación, ajuste de valor, cambio de tarifa, cierre, exportación, con usuario, fecha/hora y valores antes/después. | P0 |
| RF-129 | **Transacciones y concurrencia:** registrar un pago, su movimiento de caja y la actualización de saldo ocurre en una sola transacción de base de datos. Dos pagos simultáneos sobre la misma orden no pueden, en conjunto, superar el saldo. | P0 |
| RF-130 | **Consistencia de saldos:** el sistema ofrece una verificación que recalcula saldos desde los movimientos y alerta diferencias. | P1 |
| RF-131 | **Respaldo:** los datos financieros se incluyen en los backups y en las pruebas de restauración (RF-048). | P0 |
| RF-132 | **Separación clínica:** la información de ortodoncia (por ejemplo alambre, controles) se mantiene en el ámbito clínico, con permisos clínicos. Los reportes y exportaciones financieras no la incluyen. Cobrar un control no expone su contenido clínico. | P0 |
| RF-133 | **Importación inicial controlada:** la carga de tarifas desde la contabilidad es una operación única, auditada, ejecutada por administrador, desde un archivo privado fuera del repositorio. Los datos de pacientes **no** se importan automáticamente (P-22). | P1 |
| RF-134 | **Períodos:** el administrador puede cerrar un período. Cerrado, no admite movimientos nuevos ni modificaciones; las correcciones se hacen en el período abierto con referencia. | P1 |
| RF-135 | **Moneda:** COP, valores decimales exactos, redondeo definido por el consultorio. Fechas en UTC, mostradas en `America/Bogota`. | P0 |

### 13.11 Modelo de datos conceptual financiero

No se duplican entidades de la v1.0: `Service`, `TreatmentPlan/TreatmentItem`, `Payment/Expense` ya estaban propuestas y aquí se **precisan**.

| Entidad | Estado | Responsabilidad y relaciones |
|---|---|---|
| Service | Amplía | Categoría, tipo de precio, estado. |
| PriceHistory | **Nueva** | Historial de tarifas por servicio: valor, vigencia, usuario, motivo, estado de validación. |
| TreatmentPlan / TreatmentItem | Amplía | Valor planificado; enlace opcional a una orden de trabajo. |
| WorkOrder | **Nueva** | Orden: paciente, plan, estado, fechas, valor acordado vigente, laboratorio. |
| WorkOrderItem | **Nueva** (justificada) | Ítem de la orden con servicio y valor propio; necesaria porque un trabajo puede combinar varios procedimientos. |
| WorkOrderEvent | **Nueva** | Bitácora inmutable: cambios de estado, ajustes de valor, observaciones. |
| Laboratory | **Nueva** | Laboratorio/proveedor. |
| LaboratoryCost | **Nueva** | Costo por orden/ítem y laboratorio; tarifa de referencia opcional. |
| LaboratoryPayment | **Nueva** | Pago al laboratorio (parcial/total), medio, fecha, usuario, estado. |
| Payment | Precisa | Pago de paciente: orden/plan, valor, medio, usuario, comprobante, estado, **clave de idempotencia**, `reversa_a` para reversiones. |
| Expense / ExpenseCategory | Precisa | Gasto con categoría, soporte, estado. |
| CashMovement | **Nueva** | Libro de caja: entrada/salida, origen (pago, gasto, pago laboratorio, ajuste), valor, medio. Generado en la misma transacción; referencia única a su origen. |
| CashClosing | **Nueva** | Cierre diario: esperado, contado, diferencia, responsable. |
| FinancialPeriod | **Nueva** | Estado del período (abierto, completo, cerrado). |

**Reglas de integridad:** valores positivos; `Payment` sin UPDATE/DELETE de negocio; una reversión referencia exactamente un pago y no puede superar su valor; el estado de la orden respeta la tabla 13.3.1; cada `CashMovement` referencia un único origen; el saldo nunca se almacena como único dato de verdad: es derivable de los movimientos.

### 13.12 Integración con los módulos existentes

| Módulo | Relación |
|---|---|
| Pacientes | La orden y los pagos se asocian al paciente por identificador interno, no por nombre (hallazgo H-08). |
| Historia clínica | Los procedimientos realizados se registran en evolución (RF-028, RF-041). La orden **no** los reemplaza. |
| Tratamientos / plan | La orden nace de un ítem del plan; valor planificado y acordado pueden diferir con trazabilidad. |
| Servicios y precios | La orden toma el precio del catálogo validado o un precio personalizado justificado. |
| Documentos y consentimientos | Pueden exigirse documentos firmados antes de pasar de `CREADA` a `PENDIENTE_IMPRESION` o de entregar (regla configurable, P-26). |
| Ortodoncia | Seguimiento clínico (alambre, controles) permanece en historia; el cobro de controles es financiero, sin exponer su contenido. |
| Pagos, gastos, laboratorios | Descritos en 13.4 a 13.6. |
| Reportes | Leen movimientos; no los modifican. |

### 13.13 Flujos financieros nuevos

**FL-17. Crear una orden de trabajo**
1. Desde un ítem del plan (o directamente), el profesional crea la orden y elige servicio(s) del catálogo validado.
2. El sistema propone el precio vigente; se acepta o se ajusta con motivo (RF-087, RF-095).
3. Se indica si interviene laboratorio. Se genera el identificador. Estado `CREADA`.
4. Se registran los eventos y se audita.

**FL-18. Registrar un abono**
1. Se abre la orden y se pulsa "Registrar abono". Se capturan valor, medio y comprobante.
2. El servidor valida valor ≤ saldo y la clave de idempotencia.
3. En **una transacción**: se crea el `Payment`, se crea el `CashMovement` y se recalcula el saldo.
4. Se emite el comprobante. Si la solicitud se repite, no se duplica.

**FL-19. Corregir un pago (reversión)**
1. Un usuario con permiso selecciona el pago y su motivo.
2. El sistema crea un movimiento inverso enlazado y su movimiento de caja. El original queda visible y marcado como reversado.
3. El saldo se recalcula. Se audita.

**FL-20. Trabajo con laboratorio**
1. En `IMPRESION_REALIZADA` se asigna el laboratorio y se pasa a `EN_LABORATORIO` con fecha de envío.
2. Al recibir, se pasa a `RECIBIDA_LABORATORIO` con fecha de recepción.
3. Se registra o confirma el costo del laboratorio (`LaboratoryCost`).
4. Los pagos al laboratorio se registran aparte y reducen su saldo (`LaboratoryPayment` + movimiento de caja).

**FL-21. Entrega**
1. Con el trabajo en `LISTA_PARA_ENTREGA` se revisa el saldo y los documentos requeridos.
2. Se registran fecha real, receptor y entregador. Estado `ENTREGADA` (final).
3. Los procedimientos clínicos se registran en la evolución del paciente.

**FL-22. Registrar un gasto**
1. Se captura fecha, concepto, categoría, valor, medio, soporte.
2. En una transacción se crea el gasto y su movimiento de caja.

**FL-23. Cierre diario de caja**
1. El sistema presenta los movimientos del día y el saldo esperado.
2. El responsable cuenta el efectivo y registra el valor.
3. Se calcula la diferencia; si existe, se registra un ajuste con motivo. El cierre queda inmutable.

**FL-24. Reportes y exportación**
1. El usuario con permiso elige reporte y período.
2. El sistema muestra datos y avisa si el cálculo está incompleto.
3. Exportar genera un archivo temporal, auditado, sin datos clínicos.

### 13.14 Criterios de aceptación financieros

| ID | Criterio verificable |
|---|---|
| CA-37 | **(Crear orden)** No se puede crear una orden sin paciente, servicio validado y valor acordado; se genera identificador único y estado `CREADA`. |
| CA-38 | Una transición no listada en 13.3.1 (por ejemplo `CREADA` → `ENTREGADA` con laboratorio asignado) es rechazada. |
| CA-39 | **(Abonos)** Tres abonos parciales sobre una orden crean tres `Payment` independientes; ninguno se guarda como texto. |
| CA-40 | **(Saldo)** El saldo es igual al valor acordado menos la suma de pagos confirmados no reversados, tras cada operación. |
| CA-41 | Un abono mayor al saldo es rechazado (salvo saldo a favor habilitado). |
| CA-42 | Reenviar la misma solicitud de pago con la misma clave no crea un segundo pago. |
| CA-43 | Revertir un pago crea un movimiento inverso; el original no cambia y el saldo se recalcula. No existe operación que edite o borre un pago. |
| CA-44 | **(Laboratorio)** El costo de laboratorio queda registrado por trabajo y no aparece en ninguna vista del paciente ni de roles sin permiso. |
| CA-45 | Un pago al laboratorio reduce el saldo con ese laboratorio y genera movimiento de caja de salida. |
| CA-46 | **(Entrega)** Solo se entrega desde `LISTA_PARA_ENTREGA`; se registran fecha real y receptor; con saldo pendiente se muestra advertencia. |
| CA-47 | **(Gastos)** Un gasto exige categoría, valor y fecha; su anulación queda trazada y no lo elimina. |
| CA-48 | **(Caja)** Cada pago, gasto y pago a laboratorio genera exactamente un movimiento de caja; si falla uno, no se guarda ninguno. |
| CA-49 | El cierre diario muestra esperado, contado y diferencia; un cierre no admite cambios posteriores. |
| CA-50 | **(Margen)** El margen directo de un trabajo con costo registrado coincide con la fórmula; sin costo se muestra "incompleto". |
| CA-51 | La utilidad neta no se muestra para períodos no marcados completos. |
| CA-52 | **(Reportes)** Cada uno de los 9 reportes, con datos ficticios, coincide con el libro de movimientos. |
| CA-53 | La exportación exige permiso, queda auditada, usa enlace temporal y no incluye datos clínicos. |
| CA-54 | **(Seguridad)** Un auxiliar no puede reversar pagos, ver costos de laboratorio ni utilidades, ni siquiera por API directa. |
| CA-55 | Dos abonos simultáneos que juntos excederían el saldo: solo uno se acepta. |
| CA-56 | **(Auditoría)** Creación, ajuste, reversión, cierre y exportación financieros dejan registro con usuario, fecha y valores. |
| CA-57 | Los reportes financieros no contienen información clínica de ortodoncia. |

### 13.15 Escenarios de prueba financieros (datos ficticios)

| Escenario | Resultado esperado |
|---|---|
| Orden con 3 abonos de 100, 50, 25 sobre un acuerdo de 300 | Saldo 125; tres pagos; tres movimientos de caja. |
| Doble clic en "Registrar abono" | Un solo pago. |
| Dos usuarios abonan a la vez el saldo completo | Uno procede; el otro recibe error de saldo. |
| Se revierte el abono de 50 | Saldo 175; original visible; movimiento inverso en caja. |
| Orden con laboratorio, costo 80 y acuerdo 300, sin gastos | Margen directo 220; utilidad neta "no disponible". |
| Orden sin costo registrado | Margen "incompleto". |
| Cierre con efectivo esperado 200 y contado 190 | Diferencia −10 registrada como ajuste con motivo. |
| Auxiliar solicita exportar cartera | Denegado. |
| Intento de pasar `ENTREGADA` → `CREADA` | Rechazado. |
| Restauración de backup | Los saldos recalculados coinciden con los anteriores. |

### 13.16 Plan de implementación financiero

| Sub-fase | Contenido | Depende de |
|---|---|---|
| F5a | Catálogo, categorías, historial de precios, validación de tarifas (RF-083 a RF-089). | F1 |
| F5b | Órdenes de trabajo, estados, pagos, saldos, caja básica (RF-090 a RF-107, RF-117, RF-121). | F3, F5a |
| F5c | Laboratorios, costos, pagos al laboratorio, gastos (RF-108 a RF-116). | F5b |
| F5d | Cierre de caja, reportes, exportación, períodos, verificación de saldos (RF-118 a RF-126, RF-130, RF-134). | F5c |
| Transversal | Seguridad y auditoría (RF-127, RF-128, RF-129, RF-131 a RF-133, RF-135) se implementan desde F5b y se prueban en cada sub-fase. | F0 |

Las órdenes y pagos son P0 porque son el núcleo de la operación contable actual; las funciones de laboratorio, gastos y reportes son P1.

---

## 14. Criterios de aceptación nuevos (amplían la sección 14.1)

| ID | Área | Criterio verificable |
|---|---|---|
| CA-19 | Plantillas | Al cargar un DOCX, se conserva el original y el SHA-256 almacenado coincide con el del archivo cargado. |
| CA-20 | Plantillas | Una plantilla sin aprobación del odontólogo no puede emitirse ni enviarse a firma. |
| CA-21 | Plantillas | No existe operación que edite el texto clínico de una versión aprobada; cambiarlo crea una nueva versión. |
| CA-22 | Reglas | Al planificar un tratamiento, se proponen los documentos de la matriz; para un paciente menor se incluye PACIENTE PEDIATRICO. |
| CA-23 | Campos | Un campo obligatorio vacío impide emitir el documento; los campos clínicos no se rellenan automáticamente. |
| CA-24 | Vista previa | El firmante no puede firmar sin haber visualizado el documento completo. |
| CA-25 | Multi-firma | Con tres participantes y dos firmas hechas, el estado es `PARCIALMENTE_FIRMADO` y no `FIRMADO`. |
| CA-26 | Multi-firma | Una firma ya registrada no puede modificarse ni repetirse. |
| CA-27 | Representante | Para un menor, no se puede emitir el documento sin representante y parentesco registrados. |
| CA-28 | Autorizaciones | Marcar NO AUTORIZO en uso académico no impide firmar la atención, y viceversa; cada decisión queda como registro propio. |
| CA-29 | Autorizaciones | Ninguna casilla de autorización aparece premarcada. |
| CA-30 | Autorizaciones | Revocar una decisión crea un registro nuevo y conserva el anterior. |
| CA-31 | Sesiones | Los controles de sesión conservan fecha, procedimiento, diente (o alambre en ortodoncia) y no se editan una vez cerrados. |
| CA-32 | Integridad | El PDF final tiene SHA-256 registrado; modificar un byte hace fallar la verificación. |
| CA-33 | Conservación | Tras firmar se conservan: original DOCX, versión usada y PDF final; ninguno se sobrescribe. |
| CA-34 | Acceso | Un usuario sin permiso clínico no puede obtener el PDF ni invocando la API directamente. |
| CA-35 | Acceso | Un enlace de firma usado, vencido o alterado no permite firmar; no existe enlace público permanente. |
| CA-36 | Historia | Al firmar la HISTORIA ODONTOLÓGICA, los datos quedan además como registros estructurados de la historia clínica. |

### 14.1 Escenarios de prueba

| Escenario | Resultado esperado |
|---|---|
| Cargar plantilla, aprobarla, emitirla y luego cargar nueva versión | El documento emitido conserva su versión original. |
| Paciente de 8 años con pulpotomía | Se proponen PEDIÁTRICO, PULPOTOMÍA y ANESTESIA. Todos exigen representante. |
| Paciente con condición sistémica y exodoncia | Se propone PACIENTE CRÓNICO además de EXODONCIA. |
| Representante autoriza atención y niega uso académico | Se guardan dos decisiones distintas; la atención procede. |
| Firman paciente y odontólogo; el testigo es opcional y no firma | El documento pasa a `FIRMADO`. |
| Firman paciente y odontólogo; el testigo es obligatorio y no firma | Permanece `PARCIALMENTE_FIRMADO`. |
| Segunda apertura de un enlace remoto ya usado | Se rechaza y se registra el intento. |
| Cierre del navegador en mitad de la firma | No queda firma a medias; el enlace sigue sujeto a su expiración y reglas. |
| Alterar el PDF almacenado | La verificación SHA-256 falla y se alerta. |
| Sesión registrada con error | Se corrige con adenda; el original sigue visible. |
| Auxiliar intenta abrir un consentimiento por URL directa | Acceso denegado según permisos de backend. |
| Documento sin diente en una exodoncia | La emisión se bloquea por campo obligatorio. |

## 15. Plan de implementación (cambios a la sección 15 de la v1.0)

| Fase | Cambio |
|---|---|
| F2 – Historia clínica | Incluye modelar la HISTORIA ODONTOLÓGICA como registros estructurados (RF-073). |
| F3 – Tratamientos, documentos y firma | Se divide en sub-etapas: **F3a** plantillas y aprobación (RF-051 a RF-062); **F3b** emisión, campos y PDF; **F3c** firma múltiple, representantes y evidencia (RF-063 a RF-072); **F3d** autorizaciones y controles por sesión (RF-074 a RF-082). |
| F5 – Finanzas y reportes | Se divide en F5a a F5d (sección 13.16). Las órdenes de trabajo dependen de F3. |
| F6 – Producción | Añade validación de cada formato por el odontólogo y concepto jurídico sobre el mecanismo de firma. |

## 16. Riesgos nuevos

| ID | Riesgo | Tratamiento |
|---|---|---|
| R-01 | Los formatos usan texto fijo y casillas ■: pasar a campos estructurados puede cambiar su presentación. | Mantener el texto aprobado; mapear campos de forma explícita; validar un PDF de muestra con el odontólogo. |
| R-02 | Convertir DOCX a PDF puede alterar el diseño (tablas, casillas, imagen, encabezados). | Decidir la estrategia de generación en el diseño técnico (P-13); probar con los 14 formatos. |
| R-03 | Documentos solapados (pediátrico + procedimiento + anestesia) pueden pedir las mismas firmas varias veces. | Conjunto documental con una sola sesión de firma por participante. |
| R-04 | Datos clínicos de la plantilla copiados a mano pueden diferir de la historia clínica. | Instantánea desde la historia y revisión por el profesional antes de emitir. |
| R-05 | Tratar la tabla de sesiones como una firma genérica puede restar valor probatorio. | No sustituir sin validación del odontólogo (RF-078). |
| R-06 | Los archivos entregados contienen datos del profesional y marca del consultorio. | Tratarlos como configuración del consultorio; no copiar a la documentación pública. |

## 17. Preguntas para el odontólogo responsable

| ID | Pregunta |
|---|---|
| P-00 | ¿Prefiere un documento v1.1 consolidado y autocontenido (v1.0 + cambios) al cerrar la revisión? |
| P-01 | ¿Confirma la clasificación de la sección 3, en especial HISTORIA ODONTOLÓGICA, ANESTESIA, PACIENTE CRÓNICO y PACIENTE PEDIÁTRICO? |
| P-02 | ¿Cuáles son los campos obligatorios de cada formato? |
| P-03 | ¿Quién firma ORTODONCIA: el odontólogo tratante o el ortodoncista (otra persona)? ¿Cuándo se exige testigo? |
| P-04 | ¿Debe firmar el profesional la HISTORIA ODONTOLÓGICA? El formato solo trae su nombre impreso, no se detectó línea de firma. |
| P-05 | ¿Hay formatos para resinas y limpiezas, o no requieren documento? |
| P-06 | ¿El formato de EXODONCIA, titulado "exodoncia simple", cubre también extracciones complejas? |
| P-07 | ¿Endodoncia, carillas y ortodoncia se agregan al catálogo de servicios, que hoy no las incluye? |
| P-08 | ¿Qué condiciones de PACIENTE CRÓNICO activan automáticamente ese documento? |
| P-09 | ¿La autorización de registros (fotografías, modelos, radiografías, etc.) aplica a todos los pacientes o solo a los de pediátrico y crónico? |
| P-10 | ¿Qué nivel de evidencia se exige a la firma de cada sesión: trazo del paciente o proceso completo? |
| P-11 | ¿Se necesita siempre vista previa para el paciente antes de firmar, o puede un paciente delegar la lectura? |
| P-12 | ¿Puede el representante legal revocar las autorizaciones de imágenes? ¿Con qué trámite? |
| P-13 | ¿Es aceptable que el PDF final no sea idéntico en maquetación al Word, siempre que el texto sea idéntico? |
| P-14 | ¿Cuál es el odontograma gráfico de la historia inicial: debe conservarse como imagen o se reemplaza por el odontograma digital? |
| P-15 | ¿Hay documentos de otros especialistas o procedimientos futuros que debamos prever? |
| P-20 | La pestaña dice "DICIEMBRE" y los títulos internos "SEPTIEMBRE 2026". ¿Qué período corresponde a cada hoja? ¿Existen hojas de otros meses? |
| P-21 | La hoja de ventas, gastos y pagos a laboratorio está vacía. ¿Esos datos existen en otro registro? |
| P-22 | ¿Se empieza desde cero o se migra la cartera abierta? (Recomendado: no migrar automáticamente; cargar a mano los saldos vigentes verificados). |
| P-23 | ¿Las tarifas de `PRECIOS` están vigentes? ¿Cuáles son "desde" o variables? ¿Aplican impuestos? |
| P-24 | ¿Qué laboratorios usan? ¿El costo es fijo por tipo de trabajo o varía por trabajo? ¿Se les paga por trabajo o por corte? |
| P-25 | ¿Qué medios de pago se aceptan (efectivo, transferencia, tarjeta, otros)? |
| P-26 | ¿Se puede entregar un trabajo con saldo pendiente? ¿Quién lo autoriza? ¿Se exige documento firmado antes de iniciar o entregar? |
| P-27 | ¿Se aceptan pagos superiores al saldo (saldo a favor)? |
| P-28 | ¿Quién puede reversar o anular pagos, y en qué plazo? ¿Qué puede hacer el auxiliar en finanzas? |
| P-29 | ¿Qué trabajos llevan orden de trabajo (solo con laboratorio o todos)? ¿Los estados propuestos reflejan su proceso? |
| P-30 | ¿Cómo se cobra ortodoncia: por control, mensualidad o plan de pagos? |
| P-31 | ¿Qué categorías de gasto manejan? ¿Incluyen arriendo, nómina y servicios en la utilidad? |
| P-32 | ¿Hay caja física de efectivo y se cuenta cada día? |
| P-33 | ¿Qué comprobante entregan hoy (recibo interno, factura electrónica)? La facturación electrónica requiere validación con el contador. |
| P-34 | ¿Qué costos y gastos deben estar registrados para considerar completo un período? |
| P-35 | ¿Qué se hace con las filas sin paciente, sin valor o con abonos ambiguos en la contabilidad actual? |

## 18. Datos protegidos

Los 14 formatos entregados son **plantillas en blanco**: no se detectaron datos de pacientes. El libro de contabilidad **sí contiene datos personales y clínicos**. Ni el paquete de formatos ni el libro se versionan en Git (`.gitignore`) y no se copian a esta documentación. No se incluyen en este documento nombres, documentos de identidad ni datos del profesional que aparecen impresos en los archivos. Los ejemplos de pruebas se harán con datos ficticios.

---

## Anexo C. Análisis de la contabilidad del consultorio

Archivo analizado: libro de Excel con cinco hojas. **Solo lectura**; no se modificó ni se copió al repositorio. Este anexo contiene conteos y patrones; **no incluye nombres, teléfonos ni anotaciones clínicas**, y tampoco las tarifas.

### C.1 Estructura detectada

| Hoja | Contenido real | Tamaño |
|---|---|---|
| `PRECIOS ` (con espacio final) | Lista de 30 servicios con un valor cada uno. Sin categoría, vigencia, impuestos ni tipo de precio. | 30 filas |
| `PRECIOS LAB.` | 13 nombres de trabajos de laboratorio. **No contiene ningún valor.** | 13 filas, 1 columna |
| `TRABAJOS` | Paciente, procedimiento, valor, abonos, teléfono, fecha de impresión, fecha de entrega. | 40 filas de datos |
| `PTES ORTODONCIA` | Nombre, celular y anotación de alambre. | 12 filas |
| `VENTAS DICIEMBRE` | Tres bloques: ventas (día, procedimiento, valor), gastos (concepto, valor) y pagos al laboratorio (concepto, valor). | 31 filas |

Ninguna hoja tiene **fórmulas**: no existen totales, saldos ni resúmenes calculados.

### C.2 Hallazgos e inconsistencias (requieren confirmación del consultorio)

| ID | Hallazgo | Evidencia (sin datos personales) | Impacto en Sonrisa |
|---|---|---|---|
| H-01 | El nombre de la hoja y su título no coinciden en el período. | La pestaña dice "DICIEMBRE"; los títulos internos dicen "SEPTIEMBRE 2026"; `TRABAJOS` dice "SEPTIEMBRE". | No se puede asumir el período de ningún dato (P-20). |
| H-02 | Las ventas del mes están **vacías**. | 31 filas con el día numerado 1 a 31; 0 filas con procedimiento o valor; **0 gastos; 0 pagos a laboratorio.** Además, septiembre tiene 30 días y hay 31 filas. | La hoja funciona como plantilla; no hay ventas ni gastos reales que migrar (P-21). |
| H-03 | `PRECIOS LAB.` no tiene costos. | 13 nombres sin valor; incluye "REPARACIONES", que no existe en `PRECIOS`; el nombre de la prótesis parcial no coincide exactamente con el de `PRECIOS`. | No se puede calcular ningún margen real todavía (P-24). |
| H-04 | El catálogo de precios mezcla tipos de precio. | Un servicio "desde"; otros por unidad, por sesión o con condición ("menos de 5 dientes"); errores tipográficos en nombres; sin categoría ni fecha de vigencia. | Obliga a `tipo de precio`, categorías, historial y validación (RF-083 a RF-088). |
| H-05 | Los abonos se guardan como **texto**. | De 40 filas: 19 abonos en texto, 15 numéricos, 6 vacíos. De los 19 en texto, **18 contienen varios pagos en una sola celda** (de 2 a 5). | Requisito RF-099: un pago, un registro. La migración no puede ser automática. |
| H-06 | Formatos numéricos inconsistentes. | Signos "$", puntos como miles, un separador distinto (acento) y suma escrita dentro de la celda. Dos valores de trabajo están en texto con expresión (suma o rango). | No hay un valor acordado limpio en 2 de 40 filas. |
| H-07 | Faltan valores acordados. | 2 filas sin valor; 5 con valor pero sin abonos. | Las filas incompletas no se interpretan; se listan para aclaración (P-35). |
| H-08 | Los saldos no pueden confiarse. | De 13 filas con valor y abono numéricos, 12 tienen abono menor al valor y 1 coincide; el resto no se puede calcular por estar el abono en texto o faltar datos. | El saldo debe calcularse del libro de pagos (RF-102), no importarse. |
| H-09 | No hay fechas reales de trabajo. | `FECHA IMPRESIÓN`: 37 vacías y 3 con texto libre (notas o montos); `FECHA ENTREGA`: **40 de 40 vacías.** | No se sabe qué trabajos se entregaron; las fechas deben ser fechas (RF-093). |
| H-10 | No hay identificación única del paciente. | Solo nombre; 5 filas sin paciente pero con otros datos; sin documento. | Riesgo de homónimos o duplicados; vincular a pacientes exige verificación manual (RF-007). |
| H-11 | Teléfonos incompletos o irregulares. | 17 de 40 vacíos; 19 numéricos de 10 dígitos; 4 con dos números, rangos o texto. | Validar contacto antes de usarlo (RF-010). |
| H-12 | El procedimiento es texto libre y compuesto. | Entradas sin vínculo con el catálogo; varias combinan procedimientos con "+". | Justifica `WorkOrderItem` (RF-094). |
| H-13 | No se registran medio de pago, fecha del pago, responsable ni comprobante. | Ningún campo para ello en ninguna hoja. | RF-100 los vuelve obligatorios. |
| H-14 | **Información clínica dentro de la contabilidad.** | `PTES ORTODONCIA`: 12 anotaciones de alambre con al menos 4 formatos distintos; solo 7 de 12 con celular; sin fechas de control ni pagos. | Se trata como dato clínico, no financiero (RF-079, RF-132). |
| H-15 | No hay laboratorio identificado en ningún trabajo. | `TRABAJOS` no tiene columna de laboratorio. | RF-113: asociar laboratorio a la orden. |
| H-16 | Los datos no permiten separar vendido de cobrado. | Los abonos son el único rastro de dinero recibido; sin fecha ni medio. | Principio 13.1: vender no es cobrar. |

### C.3 Qué se reutiliza y qué no

- **Se reutiliza como punto de partida:** nombres de servicios (con categoría y tipo de precio por definir) y lista de trabajos de laboratorio. Las tarifas importadas quedan `PENDIENTE_VALIDACION` (RF-088).
- **No se migra automáticamente:** pacientes, teléfonos, abonos, saldos ni anotaciones clínicas. Una migración de la cartera abierta, si se decide, se hará **manual y verificada** con el consultorio (P-22).
- **No se usa** como fixture ni dato de pruebas. Las pruebas usan datos ficticios.
