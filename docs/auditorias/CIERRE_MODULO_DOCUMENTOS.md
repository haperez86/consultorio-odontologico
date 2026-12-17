# Cierre y validación real — Módulo de Documentos y Consentimientos

Fecha: 2026-12-17 · Rama: `feat/documents-professional-link` · Datos: solo sintéticos/DEMO.

## 1. Resumen ejecutivo

**El módulo NO se declara cerrado ni listo para producción.** El ciclo técnico completo funciona (emitir, diligenciar, revisar, aprobar, firmar presencial y remota, PDF final, integridad SHA-256, asociación al paciente), pero con el **documento original de Resinas** hay un bloqueo confirmado: sus áreas de firma miden **276 × 14 pt** y el sistema exige **≥ 60 × 24 pt**; el original no puede adjuntar mapa de campos ni firmarse sin un ajuste de formato que debe aprobar la clínica.

Para ejercitar el ciclo se usó una **copia de validación** (interlineado de 3 párrafos «Firma:» 417→720), sin validez clínica, nunca el original. Se corrigieron 2 defectos confirmados (ver §11). Pruebas automáticas en verde salvo las 2 fallas conocidas del backend (§12). Que pasen las pruebas no sustituye la validación visual con Word ni la aprobación legal/clínica.

## 2. Estado Git inicial

Rama `feat/documents-professional-link`, HEAD `ddcf592`, árbol limpio. Commits `fe53c51` (WhatsApp Fase 1) y `ddcf592` (concurrencia de agenda) presentes e intactos. **Sin commits, push, merge, PR ni despliegue** en esta fase. Estado final: 10 archivos modificados (§11) + este informe sin seguimiento.

## 3. Documento original identificado

`C:\Users\haper\Downloads\RESINAS.docx` — 297 925 bytes, SHA-256 `62e85d96878a18ab177d318afc2ee1ec0b430abfb9ccaff54d2d1ffaca47e4cf`. Las rutas `Downloads Resinas` y `Downloads\Resinas` no existen. Es una plantilla en blanco («Consentimiento informado para procedimientos de operatoria dental y restauraciones dentales»), A4, 9 secciones, 1 tabla, 14 dibujos (marca de agua/encabezados), 52 cuadros de texto. **Sin datos de pacientes** (solo metadatos de autoría). No se encontró PDF de referencia exportado desde Word. El original no se modificó (se trabajó sobre copia en carpeta temporal).

## 4. Formatos y archivos usados

Copia de trabajo `RESINAS.docx`; copia de validación `RESINAS_VALIDACION_firma.docx`; PDF base de LibreOffice 26.8.3.1; mapa de campos propio (23 campos, 3 firmas, 1 selección, modelado como los mapas de referencia de Conductos/Ortodoncia). Plantillas DEMO creadas en `sonrisa_dev`: `VAL_RESINAS`, `VAL_RESINAS_AJ` (borradores sin mapa), `VAL_RESINAS_AJ2` y `VAL_RESINAS_AJ3` (aprobadas y luego **desactivadas**). Las plantillas del usuario `001 / resina` y `DEMO_001` no se tocaron.

## 5. Resultado DOCX → PDF

Convierte a 4 páginas A4; conserva encabezado, marca de agua y secciones; el hash del PDF base es reproducible (dos conversiones idénticas). Diferencia: LibreOffice parte la tabla FECHA/PROCEDIMIENTO/DIENTE/FIRMA PACIENTE (encabezado al final de la pág. 3, filas en la 4). Sin PDF de Word no se puede afirmar fidelidad frente a Word (**pendiente D5**).

## 6. Comparación visual

Imágenes en `C:\Users\haper\Documents\Manual_Sonrisa\Documentos_Cierre\evidencias\` (fuera de Git; solo datos DEMO): `01` original convertido, `02` copia de validación, `03` vista previa diligenciada, `04`/`05` PDF final firmado (presencial / remota+presencial), 4 páginas cada uno. Observado: márgenes, logo, marca de agua, secciones y casillas se conservan; campos y trazos de firma quedan sobre sus líneas; nombre y registro del profesional impresos; fecha de firma impresa; arcada marcada. **No se hicieron capturas móviles (360/390) del documento ni se midió el PDF en Chrome móvil**: pendiente.

## 7. Campos detectados

- Importador estructurado (plantilla existente `001 resina`): detecta campos espurios (`entiendo_que_los_beneficios_esperados_incluyen`, `se_me_informo_que_…`, `comprendo_que_debo`, tres `firma`), asigna «Nombre:» del odontólogo/testigo a `patient_name` (incorrecto), solo sugiere firmante PACIENTE y no detecta la arcada.
- Mapa de fidelidad propio: `record.number`, `patient.name/document/age/phone`, `professional.name/registry`, `quadrant`, `tooth`, `superficie_s_comprometida_s`, `clinical_diagnosis`, `radiographic_diagnosis`, `declarant.name/document`, nombre/documento/fecha de cada bloque de firma; selección `arcada` (SUPERIOR/INFERIOR); firmas paciente/profesional/testigo. Las claves del mapa deben coincidir con las del formulario estructurado.
- No se inventaron campos ni se cambió contenido legal.

## 8. Resultado de cada etapa (paciente DEMO, copia de validación)

| Etapa | Resultado |
|---|---|
| Registrar plantilla + mapa + firmantes | Original: **bloqueado** (422 áreas de firma). Copia de validación: OK |
| Enviar a revisión / aprobar plantilla | OK (el mismo odontólogo propone y aprueba: H-06, ver §13) |
| Crear documento, diligenciar campos y selección | OK |
| Vista previa | OK tras alinear claves; la fecha segmentada `__/__/____` no se puede llenar (queda en blanco) |
| Emitir | OK → PENDIENTE_FIRMA, hash emitido registrado |
| Firmar antes de aprobar | Bloqueado 409 (correcto) |
| Revisión/aprobación profesional (12 ítems) | OK |
| Firma presencial (paciente + odontólogo) | OK; exige aceptar `EXPRESS_ACCEPTANCE` y `READ_COMPLETE` (422 si no) |
| Firma remota (enlace simulado + OTP) | OK; enlace de un solo uso (reuso → 410); sin envío real |
| PDF final | OK, 4 páginas |
| Asociación al paciente | OK: aparece en Documentos del paciente (estado Firmado) |
| Historia clínica | La línea de tiempo clínica **no incluye** los documentos firmados (solo diagnóstico, hallazgo, anamnesis, plan, atención). Es una decisión de producto a confirmar |

## 9. Firmas e integridad

SHA-256 del PDF final descargado = hash almacenado (`5ea3e8f3…0987`) ≠ hash del PDF emitido (`106585bd…663d`), como se espera. `POST /verify`: `valid=true`, sin problemas; las evidencias de ambas firmas apuntan al PDF emitido; PDF original, base y emitido verificados contra el registro. Documento remoto también `valid=true` (PACIENTE=REMOTE, DENTIST=IN_PERSON). Las firmas usadas son **trazos sintéticos de prueba, sin validez legal**; no se simuló firma legalmente válida.

## 10. Capturas

Ver §6 (PDF) y verificación en navegador de la ficha del documento firmado y del listado «Documentos del paciente» (6 documentos, estados Firmado/Borrador). Sin datos reales ni credenciales en capturas.

## 11. Hallazgos confirmados y corregidos

1. **Ver ≠ Descargar (confirmado y corregido).** `GET /pdf` siempre respondía `attachment` y registraba `DOWNLOADED` para cualquier lectura, incluida la carga del visor de revisión y «Ver PDF». Ahora: `?disposition=inline|attachment` (default `attachment`; otro valor → 400; el DOCX original siempre es adjunto). `inline` responde `Content-Disposition: inline`, **no** escribe `DOWNLOADED` y audita `DOCUMENT_VIEWED`. El frontend usa `inline` en «Ver PDF» y en el PDF de revisión, y `attachment` al descargar. Prueba nueva `viewingInlineIsNotRecordedAsADownloadButIsAudited` (RED observado → verde).
2. **Documento firmado mostraba un control en rojo (confirmado y corregido).** La validación automática «El documento está emitido y sin firmas» aparecía «No cumple» en un documento ya firmado. Ahora, con la aprobación vigente, se muestra como cumplida («aprobado antes de iniciar la firma»); la lógica de aprobar/devolver no cambió. Prueba nueva `aSignedDocumentDoesNotShowTheReviewGateAsFailed` (RED → verde).

Archivos: `AuditEventType`, `DocumentDeliveryService`, `PatientDocumentController`, `DocumentApprovalService`, `documents-api.service.ts`, `document-detail.page.ts`, `linked-documents.component.ts` (+ specs/tests).

## 12. Pruebas ejecutadas

- Backend, clases enfocadas: `DocumentDeliveryIntegrationTest` 7/7, `DocumentApprovalV22Test` 15/15.
- Backend completo (`./mvnw verify`, una sola corrida): **833 tests, 0 fallos, 25 errores, 17 omitidos.** Los 25 errores son exactamente `FileStorageIntegrationTest` (23, «Could not run schema statement (CREATE)») y `ClinicalRecordNumberV17MigrationTest` (2, «permission denied to create role»). **Causa no confirmada** y no comparada contra código anterior; no se cambió ningún permiso de PostgreSQL.
- Frontend: `ng test` 62 archivos / 557 tests en verde; `ng build` solo con los 2 avisos de presupuesto SCSS de agenda ya aceptados.
- Permisos: ADMIN recibe 403 en `professional-status`/emisión; DENTIST sin vínculo o con otro odontólogo recibe rechazo con mensaje claro.
- Datos profesionales vacíos (H-04): **no reproducido** — el odontólogo sale con nombre y registro cuando el usuario está vinculado; sin `userId` el sistema rechaza («El profesional debe ser un usuario activo…»).
- Accesibilidad de mensajes de validación (H-05): solo revisión de código (la página enfoca y anuncia el aviso con `role="alert"`); **no se ejecutó axe en esta fase**.

## 13. Problemas pendientes

- Original de Resinas no firmable (áreas de firma 276×14 pt).
- Fecha segmentada `__/__/____` no se completa (campo FECHA superior y fechas de firma del original; en la copia las fechas de firma sí se imprimieron).
- Importador estructurado asigna mal «Nombre:» y detecta campos espurios (D1).
- Fidelidad frente a Word sin verificar (D5); capturas móviles y prueba con Chrome móvil pendientes; axe pendiente.
- Documento firmado conserva acciones «Registrar sesión» y «Abrir PDF» (revisar con la clínica si deben ocultarse); «Anular documento» sigue disponible por diseño.
- Plantillas DEMO `VAL_RESINAS`, `VAL_RESINAS_AJ` (borradores) y 3 documentos DEMO firmados/borrador quedan en `sonrisa_dev` por trazabilidad (no se borran documentos firmados).

## 14. Decisiones para la clínica

1. Aprobar un ajuste de maquetación del original que dé espacio de firma suficiente (≥ 60×24 pt).
2. Aprobar el texto legal del consentimiento y quiénes firman (¿testigo opcional u obligatorio?).
3. H-06: hoy el mismo usuario puede proponer y aprobar una plantilla; separar proponente/aprobador es una decisión de la clínica (solo se documentó el comportamiento actual).
4. Formato de la fecha (campo segmentado vs. fecha única).
5. Si los documentos firmados deben verse en la línea de tiempo de la historia clínica.
6. Entregar PDF exportado por Word del original para comparar fidelidad.

## 15. Riesgos que impiden declarar «listo para producción»

- Original sin firma posible hasta aprobar el ajuste (decisión de la clínica).
- Fidelidad frente a Word no comprobada; validez legal de firmas/consentimiento no validada por profesional.
- 2 clases de prueba del backend fallan en este entorno (causa sin confirmar).
- Pendientes de accesibilidad móvil y de la presentación de acciones en documentos firmados.
