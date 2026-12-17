# Validación funcional — Módulo de Documentos, Consentimientos y Autorizaciones

Fecha de ejecución: 17/12/2026 · Rama `feat/documents-professional-link` · HEAD `3755bd0` · Sin cambios de código en esta fase.

Resultado global: **APROBADO CON OBSERVACIONES para el flujo completo probado con el formato de demostración `DEMO_001` v2.** No es una aprobación para uso clínico: solo existe un formato aprobado y activo (de demostración, sin validez clínica) y solo se pudo usar la sesión de odontólogo.

## 1. Entorno

| Elemento | Valor |
|---|---|
| Aplicación | Frontend Angular `localhost:4200`, backend Spring Boot `localhost:8080`, PostgreSQL `5432` (`sonrisa_dev`) |
| Navegador | Chrome, sesión ya abierta (no se escribieron ni usaron credenciales; la pantalla `/login` se fotografió vacía con un Chrome aparte) |
| Sesión probada | Rol **DENTIST** (`ODONTÓLOGO DEMO DOCUMENTOS`). Permisos de la sesión: `document:read/issue/sign/annul`, `template:manage/approve`, `patient:read`, `clinical:*` |
| Servicios locales | No se detuvieron ni modificaron |
| Paciente DEMO | `PACIENTE DEMO DOCUMENTOS` (OTRO DEMO-DOC-0001), id `be3683a1-0c62-4b0a-be55-955b057f0288`. No se crearon pacientes |
| Documento creado | `4cb8cfb6-07de-4013-9368-e0037fabbed5` (`DEMO_001` v2) |

## 2. Plantillas disponibles y su uso

Catálogo (19 plantillas), consultado en la interfaz y por API de solo lectura:

| Grupo | Estado real | Uso en esta validación |
|---|---|---|
| `DEMO_001` | v2 **vigente** (aprobada 16/12/2026), activa. Tiene además una v3 en borrador (preexistente, intacta) | **Utilizada** |
| `VAL_INV_*` (13) | Borrador, sin versión vigente, 0 documentos emitidos | No usadas |
| `001 resina` y otros borradores | Borrador, sin versión vigente | No usadas |
| `VAL_RESINAS_AJ2`, `VAL_RESINAS_AJ3` | v1 aprobada pero **inactiva** (pruebas anteriores) | No usadas (no son autorizaciones oficiales y están inactivas) |

**Limitación principal:** la petición pedía hasta tres autorizaciones representativas. Solo una cumple «aprobada y activa». No se aprobó ni activó ninguna plantilla. No hay evidencia posible para Resinas, Ortodoncia ni Conductos como documentos emitidos. Los escenarios que dependen de una segunda o tercera autorización (varios campos/secciones, más de un firmante con flujo remoto distinto, procedimiento vinculado) quedan **NO EJECUTADOS**.

Datos de `DEMO_001` v2 (se muestran en la pantalla de versión):

- Campos: Fecha (`document_date`), Nombre del paciente, **Documento del paciente \*** (obligatorio), Edad, Teléfono, Registro profesional del odontólogo (automático, no editable), Diagnóstico clínico.
- Firmantes: Paciente (obligatoria) y Odontólogo (obligatoria). Sin mapa de campos (formato estructurado).
- Flujo: emisión → revisión del odontólogo (lista de 12 puntos) → aprobación → firma(s) → PDF final.

## 3. Resultados por escenario

Clasificación: **A** = APROBADO · **AO** = APROBADO CON OBSERVACIÓN · **F** = FALLIDO · **NE** = NO EJECUTADO.

### A. Acceso

| # | Escenario | Esperado → Obtenido | Estado |
|---|---|---|---|
| A1 | Inicio de sesión | Se usó una sesión ya abierta; el login no se ejecutó. Pantalla `/login` capturada sin credenciales | NE |
| A2 | Localizar el módulo | Menú **Documentos** → `/documentos` («Plantillas documentales»); **Pacientes** → ficha → **Documentos** → `/pacientes/{id}/documentos` | A |
| A3 | Documentos y historial del paciente | Lista con documento, versión, creado, firmado, estado (7 documentos tras la prueba) | A |
| A4 | Rutas y nombres reales | `/documentos`, `/documentos/{id}`, `/documentos/{id}/versiones/{v}`, `/pacientes/{id}/documentos`, `/pacientes/{id}/documentos/nuevo`, `/pacientes/{id}/documentos/{doc}`, `/pacientes/{id}/historia` (pestañas Documentos y Línea de tiempo), `/firmar` (público) | A |

### B. Plantillas

| # | Escenario | Obtenido | Estado |
|---|---|---|---|
| B1 | Catálogo, búsqueda y filtro | Funciona. Ver observaciones OBS-1 y OBS-2 | AO |
| B2 | Versiones y estado | v3 Borrador, v2 Vigente (aprobó el odontólogo demo, 16/12/2026), v1 Borrador | A |
| B3 | Campos y firmantes de la versión | Solo lectura en versión aprobada (mensaje «Fijados: esta versión ya fue aprobada…») | A |
| B4 | Revisión del importador (`DEMO_001`) | No se abrió en esta fase. Cubierto por las pruebas automáticas y por `MEJORA_IMPORTADOR_DOCUMENTAL.md` | NE |
| B5 | Aprobar o activar plantillas | No se ejecutó por restricción expresa | NE |

### C. Emisión

| # | Escenario | Esperado → Obtenido | Estado |
|---|---|---|---|
| C1 | Paciente DEMO → Documentos → Nuevo documento | Pantalla con paciente, servicios, procedimiento, formato y firmantes | A |
| C2 | Negativa: formato fuera del conjunto de un procedimiento de resina | «La plantilla no forma parte del conjunto documental de los servicios indicados.» Se creó el borrador sin vínculo | A |
| C3 | Crear borrador y diligenciar | Borrador asociado al paciente; «Borrador guardado.» | A |
| C4 | Obligatorios, frontend | **Emitir documento** deshabilitado y «Faltan campos obligatorios (*) para poder emitir.» | A |
| C5 | Obligatorios, backend | `POST …/issue` sin el campo → **422** «Faltan campos obligatorios: Documento del paciente.» | A |
| C6 | Emitir | Aviso de confirmación; estado **Pendiente de firma** y **Pendiente de revisión**; PDF generado | A |
| C7 | Asociación al paciente | El documento figura solo en `PACIENTE DEMO DOCUMENTOS` | A |
| C8 | Vista previa del borrador (**Ver vista previa (PDF)**) | No se pulsó | NE |
| C9 | Documento ligado a un procedimiento del plan | Sin formato aprobado compatible | NE |

### D. Revisión y aprobación

| # | Escenario | Esperado → Obtenido | Estado |
|---|---|---|---|
| D1 | Documento pendiente y datos a revisar | Resumen, PDF, validaciones automáticas del sistema, lista de 12 puntos sin marcar | A |
| D2 | Negativa: aprobar con lista incompleta | `POST …/approval/approve` → **422** «Debe confirmar expresamente toda la lista de verificación. Falta: …». En la UI el botón permanece deshabilitado hasta 12/12 | A |
| D3 | Aprobar | «Documento aprobado para firma.» Estado **Aprobado para firma** | A |
| D4 | **Firmar antes de aprobar** | Frontend: sin botones de firma y aviso «Firma no disponible: …». Backend: `POST …/sign` → **409** «El documento está pendiente de revisión: el odontólogo responsable debe aprobarlo antes de la firma.» | A |
| D5 | Devolver para corrección | No ejecutado | NE |
| D6 | Invalidar la aprobación tras un cambio | No ejecutado | NE |

### E. Firma presencial

| # | Escenario | Obtenido | Estado |
|---|---|---|---|
| E1 | Firma del odontólogo con trazo sintético | Declaraciones + trazo «^» → «Firma de … registrada.» Participante **Firmó**, documento **Parcialmente firmado** | A |
| E2 | Firma presencial del paciente | No ejecutada (el paciente firmó por enlace) | NE |

### F. Firma remota

| # | Escenario | Obtenido | Estado |
|---|---|---|---|
| F1 | Generar enlace de firma | Aviso «El envío es simulado: todavía no se entrega por WhatsApp…». Vence a las 48 h y «solo sirve una vez». No se envió nada por ningún canal | AO |
| F2 | Abrir el enlace y ver la información | Se usó el paso «pegar enlace» de `/firmar`. Muestra documento, rol y vencimiento. **No** se pudo comprobar la apertura directa del enlace completo en una carga limpia (ver OBS-5) | AO |
| F3 | Código incorrecto | «El código no es correcto. Intentos restantes: 4.» | A |
| F4 | Firma remota sintética | Lectura, 2 declaraciones, trazo, confirmación → «Tu firma quedó registrada. Puedes cerrar esta página.» Documento **Firmado** | A |
| F5 | **Reutilizar el enlace** | UI: «Este enlace ya no está disponible. Pide uno nuevo al consultorio.» API `open` y `sign` → **410** «El enlace no es válido o ya no está disponible.» | A |
| F6 | Enlace vencido o revocado | No ejecutado | NE |

### G. PDF e integridad

| # | Escenario | Obtenido | Estado |
|---|---|---|---|
| G1 | Generación | PDF emitido (12 446 bytes) y final (20 995 bytes), ambos `%PDF-` y `application/pdf` | A |
| G2 | Visualizar | `disposition=inline`; **Abrir PDF** abre una pestaña. El recuadro incrustado aparece gris en las capturas automáticas y el contenido de la pestaña no fue capturable. Contenido verificado desde el archivo descargado (ver OBS-4) | AO |
| G3 | **Descargar** (real) | Clic en **Descargar PDF firmado** → archivo `documento-firmado (7).pdf` en la carpeta de descargas, 20 995 bytes, SHA-256 igual al registrado. Copia en `Manual_Sonrisa\Documentos\evidencias\` | A |
| G4 | Diferenciar visualizar/descargar | `inline` solo audita la visualización; `attachment` registra el evento `DOWNLOADED` (código `DocumentDeliveryService.viewed/downloaded`). Comprobado con eventos reales | A |
| G5 | Correspondencia documento ↔ PDF | Texto del PDF final = valores diligenciados; ambos trazos sintéticos y hora UTC de cada firma | A |
| G6 | SHA-256 | Emitido `ed2d70f6acc8f9774d632ba265154b444d3f874d62ffc144a98437f7809cc031`; final `b9dbd583e0ac165ec838acde5ffd21a0a7e61554b654ad3df383388c6fa0019c`. Registrado = recalculado en el navegador = calculado sobre el archivo descargado | A |
| G7 | Verificación documental | **Verificar integridad** → «Integridad verificada … El PDF emitido, las evidencias de firma y el PDF final coinciden con lo registrado.» | A |
| G8 | Auditoría | Eventos del documento: CREATED, ISSUED, DOWNLOADED, DOWNLOADED, SIGNED, SENT, LINK_REJECTED, VIEWED, SIGNED, VERIFIED, DOWNLOADED. Los 2 primeros DOWNLOADED provienen de mis lecturas con `attachment` por script (no hubo descarga a disco); el último es la descarga real | AO |

### H. Historia clínica

| # | Escenario | Obtenido | Estado |
|---|---|---|---|
| H1 | Pestaña **Historia clínica ▸ Documentos** | Tarjeta con estado, fechas, firmantes, `SHA-256 b9dbd583e0ac…` y botones Ver PDF/Descargar/Verificar integridad/Abrir documento. Alcance «De la historia clínica» | A |
| H2 | **Línea de tiempo** | Los documentos **no aparecen** (ni existe filtro de documentos). Se documenta sin cambiar la regla de negocio | A |
| H3 | Documento ligado a un procedimiento | No ejecutado (ver C9) | NE |
| H4 | Vista móvil (390 px) | Sin desplazamiento horizontal; menú inferior | A |

## 4. Validación por roles

Solo se dispuso de una sesión **DENTIST**. No se usaron credenciales de ADMIN para dar por probados los otros roles; ADMIN y ASSISTANT **no se probaron con sesión** (NE). Lo siguiente sale de la configuración real del backend: siembra de permisos (`V8`, `V13`) y `@PreAuthorize` de `TemplateController` y `PatientDocumentController`.

| Operación | ADMIN | DENTIST | ASSISTANT |
|---|---|---|---|
| Administrar plantillas (`template:manage`) | Sí | Sí (probado) | No |
| Aprobar plantillas (`template:approve`) | No | Sí | No |
| Consultar documentos de pacientes (`document:read`) | No | Sí (probado) | No |
| Emitir (`document:issue`) | No | Sí (probado) | No |
| Revisar y aprobar documentos (`document:issue` + odontólogo responsable) | No | Sí (probado) | No |
| Firmar y generar enlaces (`document:sign`) | No | Sí (probado) | No |
| Ver/descargar PDF (`document:read` o `document:sign`) | No | Sí (probado) | No |

Respaldo automatizado: `DocumentApprovalV22Test.adminAssistantAndAnotherDentistCannotApprove` y el resto de las pruebas de integración del paquete `documents` (ver sección 5). La visibilidad real de menús y botones para ADMIN y ASSISTANT queda pendiente de verificación con sus sesiones.

## 5. Pruebas técnicas

| Prueba | Resultado |
|---|---|
| Backend, todo el paquete `com.sonrisa.documents` (emisión, firma, aprobación, enlaces, almacenamiento/integridad, fidelidad, seguridad, importador) | **369 tests, 0 fallos, 2 errores, 12 omitidos** |
| Errores | `ClinicalRecordNumberV17MigrationTest` ×2: «se ha denegado el permiso para crear el rol» (`probeRole`). Error ambiental conocido; no se cambiaron permisos de PostgreSQL ni se atribuye causa |
| Omitidos | Pruebas que requieren variables de entorno con material privado (`SONRISA_PRIVATE_DOCX_DIR` en otros directorios, informes) |
| Frontend (`ng test`) | **63 archivos, 569 tests, todo verde** |
| Regresión del importador | Incluida en el paquete `documents` (`Docx*Test`, `DocxImporterReviewTest`, `DocxImporterKeyStabilityTest`) |
| Mapas Ortodoncia/Conductos | `ClinicFormatsFidelityTest` pasó (1 test) en la fase anterior sobre este mismo HEAD; **no se volvió a ejecutar** en esta fase (necesita otro directorio privado) |
| `ng build` | No se volvió a ejecutar (sin cambios de código desde la última corrida: solo los 2 avisos de presupuesto SCSS de agenda) |

## 6. Defectos y observaciones

No se encontraron defectos que exijan corrección de código. Observaciones:

| ID | Severidad | Descripción |
|---|---|---|
| OBS-1 | Baja (UX) | El catálogo marca «Activa» a plantillas sin versión vigente (por ejemplo las `VAL_INV_*`): puede confundir. La señal fiable es **Versión vigente** («Ninguna») |
| OBS-2 | Baja (UX) | Con 1272 px de ancho la tabla de versiones tiene desplazamiento horizontal interno (contenido 1112 px frente a 993 px) y el botón **Abrir** queda fuera de vista |
| OBS-3 | Media (contenido) | En el PDF, «Registro profesional del odontólogo» sale en blanco aunque el estado profesional es `VERIFIED`. Puede ser un dato faltante del perfil demo; el consultorio debe confirmarlo antes de usar formatos reales |
| OBS-4 | Baja | El recuadro «Vista previa del PDF completo» y la pestaña de **Abrir PDF** no se pudieron observar con la herramienta de captura (gris/URL interna). Requiere una mirada humana en el equipo real |
| OBS-5 | Media | No se verificó el flujo normal «abrir el enlace completo desde otro navegador/dispositivo». Mi método fue cambiar el fragmento `#…` dentro de `/firmar` y la pantalla no reinicializó, por lo que se usó **pegar enlace**. Pendiente de prueba manual real |
| OBS-6 | Informativa | El envío del enlace es **simulado** (WhatsApp pendiente de su fase). Hoy el personal copia y entrega enlace y código |
| OBS-7 | Informativa | Los documentos no se publican en la línea de tiempo clínica (regla actual, sin cambios) |

## 7. Incidentes y limitaciones de la ejecución

- Mis dos primeras llamadas manuales a la API devolvieron **403** por faltar el encabezado `X-XSRF-TOKEN` (la aplicación lo envía sola) y una ruta equivocada; no hubo efectos y se repitieron correctamente.
- Un intento con `?file=unsigned` devolvió 409 por parámetro inválido (valores válidos: `final`, `issued`, `filled`).
- El enlace de firma y el código se guardaron unos minutos en el almacenamiento local del navegador para poder usarlos sin imprimirlos; se borraron al terminar. No hubo envío por ningún canal.
- La descarga real dejó `documento-firmado (7).pdf` en la carpeta de descargas del usuario (copia en `evidencias\`).
- El documento de prueba `4cb8cfb6…` queda en `sonrisa_dev` como **FIRMADO** (datos sintéticos, «sin validez clínica»). No se modificaron ni eliminaron documentos existentes.
- Verificado sin cambios: 15/15 hashes de los DOCX originales; 13 `VAL_INV_*` en Borrador, sin versión vigente y sin documentos emitidos; Git limpio salvo este informe.

## 8. Pendientes funcionales y decisiones del consultorio

1. Aprobar y activar al menos un formato real (Resinas, Ortodoncia, Conductos) para validar más autorizaciones; hoy solo hay un formato de demostración.
2. Repetir la validación con sesiones **ADMIN** y **ASSISTANT** y con la apertura real del enlace remoto desde otro dispositivo.
3. Confirmar el origen del **Registro profesional** y que aparezca en el PDF (OBS-3).
4. Decidir si los documentos deben figurar en la línea de tiempo clínica (hoy no).
5. Probar: firma presencial del paciente, enlace vencido/revocado, devolver para corrección, aprobación invalidada, anular y expirar.
6. Decidir si el catálogo debe distinguir visualmente «Activa» de «sin versión vigente» (OBS-1) y mostrar las acciones de la tabla de versiones sin desplazar (OBS-2).

## 9. Evidencias

- Manual: `C:\Users\haper\Documents\Manual_Sonrisa\Documentos\Manual_Usuario_Documentos.{docx,pdf,md}` (31 páginas, 35 figuras).
- Capturas (fuera de Git): `…\Manual_Sonrisa\Documentos\capturas\` (40 archivos, con llamadas numeradas; valores de enlace/código enmascarados; sin contraseñas).
- PDF final de la prueba: `…\Manual_Sonrisa\Documentos\evidencias\DEMO_001_v2_firmado.pdf`.
