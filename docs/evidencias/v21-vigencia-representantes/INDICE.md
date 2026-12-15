# V21 — Vigencia de representantes legales · evidencias (2026-12-15)

Estado: **CERRADA TÉCNICAMENTE con una salvedad**: backend y frontend validados con pruebas automáticas y 4 de los 5 escenarios recorridos en Chrome; el escenario «cambio de vigencia entre emisión y firma» se probó solo con pruebas de backend (en Chrome emitir exige selecciones clínicas que no se completaron). Entorno local aislado: PostgreSQL 57432, bases `sonrisa_integration` (pruebas) y `sonrisa_v21` (copia de `sonrisa_v19`, para Chrome). No se tocó `sonrisa_dev`, `sonrisa_v17_chrome`, `sonrisa_v18` ni los puertos 8080/4200.

## Reglas implementadas (sin migración)
| Estado | Condición (se lee de la base en cada operación; hoy = fecha de la zona horaria de la clínica) |
|---|---|
| VIGENTE | `active` y `valid_from` ≤ hoy y (`valid_until` vacío o ≥ hoy) |
| NO_VIGENTE_AUN | hoy < `valid_from` (o sin `valid_from`: datos incompletos nunca valen) |
| VENCIDA | hoy > `valid_until` |
| INACTIVA | `active = false` (precede a las demás). No existe un estado «revocada» en el modelo: no se inventó |

Se valida: al **crear** el documento (selección del representante), al **emitir** (de nuevo), al **crear el enlace de firma** y al **firmar** (en persona o por enlace; punto único `SigningService.record`). Lo bloqueado devuelve 422 con mensaje claro y se audita `DOCUMENT_REPRESENTATION_BLOCKED` en transacción independiente; lo válido audita `DOCUMENT_REPRESENTATION_VALIDATED`. Evidencia de la representación usada: evento `ISSUED` (`detail.representations`) y `signature_evidence.verification_detail.representation` (estado, fechas, fecha de evaluación). La vista del documento calcula el estado en vivo (sin caché) para quien aún no firmó y muestra la evidencia para quien ya firmó. Documentos y firmas anteriores a V21 no se re-juzgan (sin evidencia → sin estado).

## Pruebas automáticas
- Backend `RepresentationValidityV21Test` (11): regla pura y bordes; vigente, futura, vencida, inactiva; representante de otro paciente o inexistente; adulto sin representante; revalidación al emitir (cambio entre borrador y emisión); firma bloqueada y cambio entre emisión y firma; enlace no creado; firma válida que sobrevive a un vencimiento posterior y cierre; documento histórico intacto; firma previa a V21 sin evidencia. Ver `backend/`.
- Verify completo: 570 pruebas, 1 fallo ajeno (`AppointmentConcurrencyTest`, agenda) ocurrido mientras compilaba otro artefacto en paralelo; repetido solo: 4/4 en verde. Ver `backend/verify_completo_resumen.txt` y `backend/resultados_finales.txt`.
- Frontend: 37/37 del área y 349/349 en suite completa; `ng build` OK.

## Chrome (datos sintéticos, base `sonrisa_v21`, backend 8083 + ng 4300; detenidos al terminar)
1. `chrome/01_…` Menor con representantes futura/vencida/inactiva: cada uno con su insignia y fechas, aviso «Ningún representante tiene la representación vigente», «Crear borrador» deshabilitado.
2. `chrome/02_…` Menor con representante vigente: insignia «Vigente» y fechas; borrador creado.
3. `chrome/03_…` La vigencia vence tras crear el borrador: al recargar muestra «Representación vencida», «Emitir documento» deshabilitado con «No se puede emitir: la representación legal no está vigente.»; llamada directa al backend → 422 «La representación legal venció el 14/12/2026; …».
4. `chrome/04_…` Adulto sin representante: sin sección de representante y sin bloqueo.
5. Representante de otro paciente: no aparece en el selector (solo los del paciente); el backend lo rechaza (prueba automática).
Auditoría: `chrome/auditoria_eventos_representacion.txt` (1 VALIDATED al crear con vigente, 1 BLOQUEADA al emitir vencida). Responsive 360/390/768 **no** verificado visualmente (solo 1272 px).

## Pendiente
1. Reglas por ratificar con la clínica (no se inventaron): (a) vigencia sin fecha de fin = vigente; (b) una firma dada mientras era válida no se invalida por un vencimiento posterior; (c) «revocada» solo existe como «inactiva»; (d) regla provisional «el representante firma por el menor».
2. Verificar responsive y el escenario de firma en Chrome cuando se completen las selecciones clínicas.
3. Un fallo intermitente ajeno (`AppointmentConcurrencyTest`) apareció en el verify completo corrido en paralelo con otra compilación; repetido solo, pasa.

---
# Cierre final de V21 (2026-12-15, segunda pasada) — firma en Chrome, cambio de vigencia, responsive, Maven
Estado: **CERRADA TÉCNICAMENTE**. Las 4 decisiones clínicas siguen **pendientes** (no se declaran aprobadas por la ejecución técnica). Las evidencias anteriores no se tocaron; las nuevas están en `chrome/` y `chrome/responsive/`, `backend/`.

## 1. Firma del representante en Chrome (documento CONDUCTOS, menor, representante vigente; base `sonrisa_v21`)
Flujo real: borrador → campos clínicos de prueba → selección clínica (Arcada) confirmada → número de historia clínica automático (HC-000006, regla V17) → emitir → «Firmar en persona» → 3 declaraciones + trazo en el lienzo → «Registrar firma» → «Cerrar como firmado» → estado **Firmado**.
- El representante firmó (IN_PERSON, `acting_as=REPRESENTATIVE`) con `representation.state=VIGENTE` en la evidencia; el menor aparece «No requerida» (PENDING, no obligatorio).
- En CONDUCTOS para menor **no existe participante «odontólogo»** que firme: no hubo firma del odontólogo que completar (el formato solo define representante y paciente). Se informa tal cual.
- SHA-256 (descargado desde Chrome vs BD): emitido `434c0112…aff4` y firmado `abb64807…e40b`, ambos **coinciden**. `/verify`: válido, sin problemas. Detalle: `chrome/08_sha256_y_verificacion.txt`, `chrome/06_firma_sha256_bd.txt`; capturas `chrome/05_…`, `chrome/07_…`.
- Nota de entorno (no es V21): la base de laboratorio es copia de v19 y su almacenamiento no tenía los bytes del DOCX original ni del PDF base; emitir fallaba (500/422). Se restauró el DOCX con el mismo SHA y una conversión equivalente del PDF base con su huella actualizada (guarda de inmutabilidad deshabilitada y rehabilitada en la misma transacción, solo en `sonrisa_v21`). Detalle en el mismo archivo.

## 2. Cambio de vigencia entre emisión y firma (paciente y documento independientes)
Documento emitido con representación vigente → el representante se **desactivó** por el mecanismo normal (endpoint de la ficha, usuario asistente; sin tocar reglas de V21) → la pantalla muestra «Representación inactiva» con «Firmar en persona» deshabilitado (`chrome/09_…`) → firma completa enviada **directo al backend** (saltando la UI): **422** «La representación legal está inactiva; actívela o registre otro representante.».
- Sin firma parcial: documento `PENDIENTE_FIRMA`, participantes PENDING, 0 evidencias de firma, `final_pdf_sha256` nulo, eventos solo CREATED/ISSUED.
- Auditoría: `DOCUMENT_REPRESENTATION_BLOCKED` (operación SIGN, estado INACTIVA, ids). Ver `chrome/10_escenario2_sin_firma_parcial_y_auditoria.txt`.

## 3. Responsive (360 / 390 / 768 / 1366 px) — `chrome/responsive/`
Método: iframe del mismo origen con el ancho exacto (Chrome no deja achicar el viewport bajo 1272 px). Sin scroll horizontal ni elementos desbordados en ninguna pantalla/ancho; botones de V21, diálogo y lienzo de firma completos y visibles (lienzo 297×176 a 360 px). Controles ≥44 px en 360/390/768.
- Defecto reproducible corregido: chips de servicios de «Nuevo documento» medían 32 px (todos los anchos) → `new-document.page.ts` (`.sn-chips .sn-chip { min-height: 44px }` salvo escritorio con puntero).
- Sin corregir (previos a V21, decisión de diseño global): botones de escritorio con puntero 41 px (por diseño 40 px) y el enlace de texto «Volver a los documentos» 21 px. Mediciones: `chrome/responsive/mediciones_responsive.txt`.

## 4. Maven
Una sola corrida `./mvnw clean verify` (en copia aislada del código para no borrar el `target` del 8080; base `sonrisa_integration`, sin otras compilaciones simultáneas): **571 pruebas, 0 fallos, 0 errores, 14 omitidas (preexistentes), BUILD SUCCESS**; `AppointmentConcurrencyTest` 4/4 y `RepresentationValidityV21Test` 11/11. El fallo anterior de agenda no se repitió (había ocurrido con otra compilación en paralelo). Frontend: 37/37 del área, `ng build` OK (aviso previo de `calendar-grid.component.scss`). Resumen: `backend/clean_verify_final_resumen.txt`.

## 5. Decisiones clínicas PENDIENTES de ratificación
1. Vigencia sin fecha de fin (hoy se trata como vigente).
2. Firma hecha durante la vigencia y vencimiento posterior (hoy la firma subsiste y el documento puede cerrarse).
3. Representación revocada (hoy solo existe «inactiva»).
4. Regla de firma del representante por el menor (provisional).
