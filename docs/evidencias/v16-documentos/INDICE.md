# Evidencias V16 — Prueba visual y funcional de documentos

Rama `feat/documents-professional-link` · commits `b415d0e`, `859e2a9` · entorno local aislado, datos ficticios (DEV) · actualizado 14/12/2026.

- Informe: `Informe_Prueba_Visual_V16.docx` y `.pdf` (regenerado desde el DOCX). Pruebas A–F en orden; Prueba G (corrección H-01) en la sección 13; entrega H-02 (pantalla de profesionales) en la sección 14.
- `originales/`: capturas PNG nativas de Chrome sin anotar. `anotadas/`: mismas capturas con recuadros numerados. `pdf/`: PDF generados por la aplicación.
- Las capturas «API» son respuestas reales del backend; las de «consulta» son salida real de psql/pdftotext como imagen. Ninguna es un render de pruebas automatizadas.
- Todo se probó con DOCX sintéticos; la validación con los formatos reales del consultorio sigue pendiente.
- Estas carpetas no están versionadas. No contienen datos reales ni contraseñas.

| # | Sección | Captura | Qué demuestra |
|---|---|---|---|
| 1 | A — Vinculación (API) | `01-login-administrador.png` | Inicio de sesión del administrador DEV |
| 2 | A — Vinculación (API) | `01b-panel-administrador.png` | Panel del administrador tras iniciar sesión |
| 3 | A — Vinculación (API) | `02-perfil-profesional-api.png` | Perfil profesional DEV (respuesta de la API, vista en el navegador) |
| 4 | A — Vinculación (API) | `03-vinculos-antes-api.png` | Vínculos antes de vincular (API) |
| 5 | A — Vinculación (API) | `01c-login-odontologo.png` | Inicio de sesión del odontólogo DEV (aún sin vínculo) |
| 6 | A — Vinculación (API) | `03b-odontologo-sesion-api.png` | Usuario antes de la vinculación (sesión, API) |
| 7 | A — Vinculación (API) | `04a-nuevo-documento-seleccion.png` | Odontólogo sin vínculo: elige el formato |
| 8 | A — Vinculación (API) | `04b-sin-vinculo-borrador-bloqueado.png` | Sin vínculo no se puede crear el documento |
| 9 | A — Vinculación (API) | `03c-vinculos-despues-guardar-api.png` | Resultado tras guardar la vinculación (API) |
| 10 | A — Vinculación (API) | `03d-auditoria-vinculo-api.png` | Auditoría: vínculos creados (API) |
| 11 | A — Vinculación (API) | `03e-auditoria-rechazos-api.png` | Auditoría: intentos rechazados (API) |
| 12 | A — Vinculación (API) | `03f-odontologo-estado-verificado-api.png` | Estado del perfil del odontólogo tras vincular (API) |
| 13 | B — Emisión | `05a-documentos-paciente-vacio.png` | Documentos del paciente ficticio (vacío) |
| 14 | B — Emisión | `05b-nuevo-documento-verificado.png` | Con vínculo: el formulario ya permite crear el borrador |
| 15 | B — Emisión | `05c-borrador-creado.png` | Borrador con datos del profesional prellenados (formato 1) |
| 16 | B — Emisión | `06a-borrador-observaciones-completadas.png` | Se completan las observaciones (campo manual) |
| 17 | B — Emisión | `H01-error-guardar-borrador-campo-profesional.png` | DEFECTO H-01 (RESUELTO, ver Prueba G): «Guardar borrador» falla en la interfaz |
| 18 | B — Emisión | `06a-borrador-completo-listo-para-emitir.png` | Borrador completo (formato 1) |
| 19 | B — Emisión | `06d-emitir-confirmacion.png` | Confirmación de emisión (formato 1) |
| 20 | B — Emisión | `07a-documento-emitido-pendiente-firma.png` | Documento 1 emitido, pendiente de firma |
| 21 | B — Emisión | `07b-pdf-emitido-pagina-1.png` | PDF emitido del formato 1 |
| 22 | B — Emisión | `08a-nuevo-documento-formato-con-profesional.png` | Nuevo documento con el formato 2 (imprime registro y especialidad) |
| 23 | B — Emisión | `08b-borrador-datos-profesional-prellenados.png` | Borrador creado (formato 2) |
| 24 | B — Emisión | `08c-borrador-completo.png` | Borrador completo listo para emitir (formato 2) |
| 25 | B — Emisión | `08d-emitir-confirmacion.png` | Confirmación de emisión (formato 2) |
| 26 | B — Emisión | `09a-documento-emitido-pendiente-firma.png` | Documento 2 emitido, pendiente de firma |
| 27 | B — Emisión | `09b-pdf-emitido-pagina-1.png` | PDF emitido del documento 2 |
| 28 | C — Snapshot | `10-snapshot-profesional-consulta.png` | Snapshot profesional del documento 2 |
| 29 | D — Firma | `11-documento-pendiente-firma.png` | Documento 2 pendiente de firma |
| 30 | D — Firma | `11a-firma-odontologo-dialogo.png` | Diálogo de firma del odontólogo |
| 31 | D — Firma | `11b-firma-odontologo-trazo-y-aceptacion.png` | Firma del odontólogo: aceptación y trazo |
| 32 | D — Firma | `11c-firma-odontologo-registrada.png` | Firma del odontólogo registrada |
| 33 | D — Firma | `12a-firma-paciente-prueba-trazo-y-aceptacion.png` | Firma de la paciente ficticia (en persona) |
| 34 | D — Firma | `12b-documento-firmado.png` | Documento 2 firmado |
| 35 | D — Firma | `12c-pdf-firmado-pagina-1.png` | PDF firmado |
| 36 | D — Firma | `13-verificar-integridad.png` | Verificación de integridad |
| 37 | D — Firma | `14-snapshot-y-evidencias-tras-firma.png` | Snapshot intacto y evidencias tras la firma |
| 38 | E — Cambio de perfil | `15a-borrador-antes-de-cambiar-perfil.png` | Borrador creado antes de cambiar el perfil |
| 39 | E — Cambio de perfil | `15b-conflicto-profesional-409.png` | Emisión rechazada: el perfil cambió (HTTP 409) |
| 40 | E — Cambio de perfil | `16a-nuevo-borrador-datos-actualizados.png` | Nuevo borrador con los datos actuales |
| 41 | E — Cambio de perfil | `16b-nuevo-documento-emitido.png` | Nuevo documento emitido |
| 42 | E — Cambio de perfil | `17-snapshot-independiente-de-cambios-posteriores.png` | Cada snapshot conserva los datos de su emisión |
| 43 | F — Histórico | `18-documentos-historicos-intactos.png` | Documentos anteriores a V16 intactos |
| 44 | G — Corrección H-01 | `FIX-01-borrador-creado-profesional-solo-lectura.png` | Borrador con datos profesionales de solo lectura |
| 45 | G — Corrección H-01 | `FIX-02-observaciones-completadas.png` | Se completan las observaciones |
| 46 | G — Corrección H-01 | `FIX-03-borrador-guardado-sin-error.png` | Guardar borrador sin error |
| 47 | G — Corrección H-01 | `FIX-04-recargada-observaciones-permanecen.png` | Tras recargar, las observaciones permanecen |
| 48 | G — Corrección H-01 | `FIX-05-emitir-confirmacion.png` | Confirmación de emisión |
| 49 | G — Corrección H-01 | `FIX-06-documento-emitido.png` | Documento emitido |
| 50 | G — Corrección H-01 | `FIX-07-sin-vinculo-sigue-bloqueado.png` | Usuario sin vínculo sigue bloqueado |
| 51 | H-02 — Pantalla de profesionales | `H2-01-login-administrador.png` | Inicio de sesión del administrador |
| 52 | H-02 — Pantalla de profesionales | `H2-02-panel-con-menu-profesionales.png` | Menú con la nueva opción «Profesionales» |
| 53 | H-02 — Pantalla de profesionales | `H2-03-lista-profesionales.png` | Lista de perfiles profesionales |
| 54 | H-02 — Pantalla de profesionales | `H2-04-nuevo-perfil-formulario.png` | Nuevo perfil profesional (formulario) |
| 55 | H-02 — Pantalla de profesionales | `H2-05-perfil-creado-incompleto.png` | Perfil creado con información incompleta |
| 56 | H-02 — Pantalla de profesionales | `H2-06-registro-duplicado-rechazado.png` | Registro profesional duplicado rechazado |
| 57 | H-02 — Pantalla de profesionales | `H2-07-registro-corregido.png` | Registro corregido |
| 58 | H-02 — Pantalla de profesionales | `H2-08-perfil-completo-guardado.png` | Perfil completo guardado |
| 59 | H-02 — Pantalla de profesionales | `H2-09-asociar-usuario-seleccionado.png` | Asociar: elegir el usuario |
| 60 | H-02 — Pantalla de profesionales | `H2-10-confirmacion-ambos-lados.png` | Confirmación con los datos de ambos lados |
| 61 | H-02 — Pantalla de profesionales | `H2-11-confirmacion-marcada.png` | Confirmación explícita marcada |
| 62 | H-02 — Pantalla de profesionales | `H2-12-asociacion-creada.png` | Asociación creada |
| 63 | H-02 — Pantalla de profesionales | `H2-13-bloqueo-usuario-desactivado.png` | Bloqueo: usuario desactivado |
| 64 | H-02 — Pantalla de profesionales | `H2-14-bloqueo-sin-rol-odontologo.png` | Bloqueo: usuario sin rol de odontólogo |
| 65 | H-02 — Pantalla de profesionales | `H2-15-bloqueo-usuario-ya-asociado.png` | Bloqueo: usuario ya asociado |
| 66 | H-02 — Pantalla de profesionales | `H2-16-confirmar-desactivar-perfil.png` | Confirmación para desactivar un perfil |
| 67 | H-02 — Pantalla de profesionales | `H2-17-perfil-inactivo-no-se-asocia.png` | Perfil inactivo: no se puede asociar |
| 68 | H-02 — Pantalla de profesionales | `H2-18-desvincular-sin-motivo.png` | Desvincular: el motivo es obligatorio |
| 69 | H-02 — Pantalla de profesionales | `H2-19-desvincular-con-motivo.png` | Desvincular con motivo |
| 70 | H-02 — Pantalla de profesionales | `H2-20-desvinculado-historial-conservado.png` | Desvinculación realizada |
| 71 | H-02 — Pantalla de profesionales | `H2-21-historial-asociaciones.png` | Historial de asociaciones |
| 72 | H-02 — Pantalla de profesionales | `H2-22-reasociacion.png` | Reasociación posterior |
| 73 | H-02 — Pantalla de profesionales | `H2-23-historial-con-reasociacion.png` | Historial con la reasociación |
| 74 | H-02 — Pantalla de profesionales | `H2-24-dentist-menu-sin-profesionales.png` | Odontólogo: el menú no ofrece Profesionales |
| 75 | H-02 — Pantalla de profesionales | `H2-25-dentist-sin-acceso.png` | Odontólogo: acceso directo a /profesionales |
| 76 | H-02 — Pantalla de profesionales | `H2-24-asistente-menu-sin-profesionales.png` | Asistente: el menú no ofrece Profesionales |
| 77 | H-02 — Pantalla de profesionales | `H2-25-asistente-sin-acceso.png` | Asistente: acceso directo a /profesionales |
| 78 | H-02 — Pantalla de profesionales | `H2-26-autoasignacion-bloqueada.png` | Autoasignación bloqueada |

## Hallazgos

- **H-01**: RESUELTO (frontend; sin commit).
- **H-02**: RESUELTO en la interfaz (pantalla /profesionales; sin commit, pendiente de revisión).
- **H-03**: RESUELTO para los formatos reales (backend; sin commit, pendiente de revisión). Ver sección 15 del informe.

## Sin aprobar para producción

Siguen pendientes: H-04 (campos de encabezado de los formatos reales), separación de roles PostgreSQL y endurecimiento para producción.

## H-03 — Firma de cada participante en su espacio del PDF original (sin commit)
- Informe: sección 15 de `Informe_Prueba_Visual_V16.docx` / `.pdf` (110 páginas).
- Capturas reales de Chrome (originales/): `h3-conductos-*` y `h3-ortodoncia-*` (adulto con testigo, adulto sin testigo, menor con representante: emitido, firmas, cierre, integridad) y `h3-bloqueo-*` (aprobación bloqueada por falta de área de firma).
- PDF reales emitidos/firmados por la aplicación con datos ficticios (pdf/): `B_<FORMATO>_<escenario>_issued.pdf` y `_final.pdf`; recortes de las áreas de firma `h3-crop-B_*.png` (render automatizado, no captura).
- Manual paso a paso: `MANUAL_Documentos_Firmas_V16.md`.
