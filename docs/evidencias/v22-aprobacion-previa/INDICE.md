# V22 — Aprobación formal del odontólogo antes de la firma

Estado: **CERRADA TÉCNICAMENTE** (validación en Chrome del 15/12/2026, ver sección final). Sin commit ni push.

## Persistencia (sin migración Flyway; V20 no se compromete)
- Cada paso es un evento append-only en `audit_event` (V3): `DOCUMENT_REVIEW_REQUESTED` (al emitir), `DOCUMENT_APPROVED`, `DOCUMENT_CORRECTION_REQUESTED`, `DOCUMENT_APPROVAL_INVALIDATED`, `DOCUMENT_SIGNING_BLOCKED`. `details` (jsonb) lleva documento, paciente, historia, ítem de tratamiento, id y usuario del profesional, fecha con huso horario de la clínica, versión de plantilla, hash del PDF, del mapa y del PDF base, huella (fingerprint) con sus componentes y las 12 respuestas.
- Nombre y matrícula del profesional **no** se guardan en la auditoría (una prueba previa lo prohíbe): se leen de `clinic_professional` al mostrar.
- Documento anterior a V22 = sin evento `REVIEW_REQUESTED`: nunca se bloquea.
- Límite: `audit_event` no tiene índice por `details->>'documentId'`; adecuado a este volumen. Un índice requeriría migración (decisión pendiente).

## Reglas implementadas
- Aprobador: `document:issue` (solo DENTIST lo tiene) + ser el profesional responsable (snapshot V16 vía `requireValidForSigning`; sin snapshot: quien emitió o el odontólogo participante) y perfil verificado. ADMIN/ASSISTANT → 403.
- Checklist: 12 confirmaciones explícitas, ninguna automática; validaciones automáticas separadas (PDF verificable por bytes y SHA-256, mapa/PDF base congelados, plantilla, campos obligatorios, selecciones, participantes, representación vigente).
- Devolver para corrección: motivo obligatorio (5–500).
- Huella sobre: PDF, mapa, PDF base, plantilla, valores, paciente/procedimiento, participantes, representantes (identidad) y snapshot profesional. Se recalcula y se relee el PDF al firmar en persona, al crear enlace y al firmar por enlace; si difiere → 409, evento `APPROVAL_INVALIDATED` (transacción propia) y nueva revisión.
- Decisión de diseño: la vigencia del representante (activa/desde/hasta) **no** entra en la huella; la sigue juzgando V21 con su propio mensaje (no se reabre V21). Cambios de identidad del representante sí invalidan.
- Un documento emitido está congelado por triggers de V14 (valores, participantes, PDF): «modificar» contenido implica anular y emitir otro; la re-aprobación del mismo documento cubre cambios de representante y restauración del PDF.
- No hay envío externo: el enlace sigue SIMULADO; el botón pasó a «Generar enlace de firma».

## Resultados observados
- Entorno: PostgreSQL 17 desechable propio en 127.0.0.1:57432, base `sonrisa_v22_it` (no `sonrisa_dev`, no 5432; puertos 8080/4200 intactos).
- `DocumentApprovalV22Test`: 14/14 (17 casos del pedido cubiertos; participantes/valores congelados por BD se prueban como tal).
- Módulo `documents`: 291 ejecutadas, 0 fallos.
- Suite backend completa (`./mvnw -o test`, una corrida): **585 pruebas, 0 fallos, 0 errores, 14 omitidas (preexistentes), BUILD SUCCESS**.
- Frontend (reporte del escritor, no re-ejecutado por el orquestador): `ng test` 365/365; `document-approval.component.spec` 10; `patient-documents.spec` 43; `ng build` OK (aviso previo de `calendar-grid.component.scss`).
- Pruebas existentes adaptadas (sin reducir cobertura): ahora aprueban antes de firmar (`issued()` aprueba; `issuedPendingReview()` no).

## Defectos corregidos durante la implementación
1. Auditoría con nombre/matrícula del profesional (violaba prueba previa) → se leen al mostrar.
2. Bucle infinito de un `effect` del PDF en el frontend (`untracked`).
3. Prueba mal planteada de cambio de participantes: la BD ya lo prohíbe tras emitir.

## Pendiente para cerrar V22
1. Chrome: 14 escenarios + capturas (en esta carpeta) con usuarios y pacientes sintéticos, backend en puerto distinto de 8080 y base copia aislada.
2. Responsive 360/390/768/1366 con capturas.
3. Verificar SHA-256 del PDF descargado vs. aprobación en pantalla.
4. Revisar con la clínica: «Devolver» en la UI solo en PENDING_REVIEW/INVALIDATED (el backend lo permite también en APPROVED); campo «procedimiento» no visible (falta en `DocumentView`).

## Validación final en Chrome (15/12/2026)

Entorno aislado: PostgreSQL propio (127.0.0.1:57432, BD `sonrisa_v22_chrome`, datos sintéticos), backend :8091, frontend :4300. No se tocaron 8080, 4200, 5432 ni `sonrisa_dev`.

| # | Escenario | Resultado en Chrome | Backend / auditoría |
|---|---|---|---|
| 1 | Documento pendiente de revisión | PASS (`chrome/esc01`) | evento REVIEW_REQUESTED |
| 2 | Checklist incompleto (11/12) | PASS: «Aprobar» deshabilitado (`esc02`) | API 422; firma y enlace 409; 2 eventos SIGNING_BLOCKED |
| 3 | Asistente | PASS: «Sin acceso» (`esc03`) | aprobar y devolver 403 |
| 4 | Administrador | PASS (`esc04`) | 403 |
| 5 | Odontólogo sin vínculo | PASS: «Aprobar» bloqueado con motivo (`esc05`) | 422 |
| 6 | Odontóloga responsable aprueba | PASS (`esc06`) | DOCUMENT_APPROVED con huella y SHA-256 |
| 7 | Firma antes de aprobar | PASS (API en Chrome; la UI oculta los botones) | 409 |
| 8 | Paciente firma tras aprobación | PASS (`esc08`) | SIGNED; luego odontóloga → FIRMADO |
| 9 | Representante vigente firma | PASS (`esc09`) | SIGNED con representación vigente |
| 10 | Devolver con motivo | PASS (`esc10-*`) | CORRECTION_REQUESTED con motivo |
| 11 | Cambio de identidad del representante tras aprobar | PASS: «Aprobación invalidada» (`esc11`) | enlace 409; evento INVALIDATED |
| 12 | Nueva aprobación | PASS (`esc12`) | nuevo DOCUMENT_APPROVED |
| 13 | Historial | PASS (`esc13`) | `auditoria-chrome.txt` |
| 14 | SHA-256 | PASS | PDF emitido descargado = evidencia de aprobación = `unsigned_pdf_sha256` = `stored_file.sha256` (prefijo `c5ba12f48a6f`); PDF final descargado = hash del documento (prefijo `81694c7388ff`) |

Decisión C verificada: «Devolver» no se ofrece en documento aprobado y el backend responde 409.

Responsive (iframe del mismo origen, la ventana real no cambia el viewport; anchos medidos 360/390/768/1366): sin scroll horizontal, 0 elementos fuera de pantalla, 12 casillas, botones de 44 px de alto, vista previa del PDF 279/309/575/981 px de ancho, diálogo de devolución dentro de pantalla con sus botones visibles. Capturas `chrome/resp-*.jpg`.

Pruebas automáticas: frontend 365 OK + `ng build` OK (aviso previo de presupuesto en calendar-grid.component.scss); backend completo **585 pruebas, 0 fallos, 0 errores, 14 omitidas** (BD aislada `sonrisa_v22_it`, sin compilaciones simultáneas).

Observaciones pendientes (no bloquean): (1) los intentos rechazados de aprobar (403/422) no generan evento de auditoría propio; (2) tras una devolución el diseño permite aprobar de nuevo sin cambio de contenido (el documento emitido está congelado); (3) en 360/390 px la barra inferior fija tapa parte del final de la página; (4) la altura de la fila de cada casilla es 22 px (menor que 44 px recomendado); (5) el menor, participante opcional, queda pendiente y el documento sigue «Parcialmente firmado» (comportamiento previo).
