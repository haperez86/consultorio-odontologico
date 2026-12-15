# Cierre de pendientes V17 / D1 / D2 (datos sintéticos; BD aislada `sonrisa_v17_chrome`, backend 8082, UI 4300)
Contenido privado (formatos de la clínica): NO subir a Git. Evidencias anteriores intactas en `docs/evidencias/v17-d1-d2-chrome/`.

## Escenario 12 — sugerencia de arcada (e12/)
Causa del bloqueo: el backend ya aceptaba `treatmentItemId` al crear el documento y calculaba la sugerencia desde el diente del ítem,
pero el formulario «Nuevo documento» nunca enviaba ese dato. Se agregó el selector opcional «Procedimiento del plan de tratamiento».
- `e12_01…jpg` sugerencia «Inferior» visible, nada marcado, «Falta confirmar», Emitir deshabilitado.
- `e12_02…jpg` «Usar sugerencia» solo marca el borrador: «Cambios sin confirmar», Emitir sigue bloqueado.
- `e12_03…jpg` «Confirmado» → emisión correcta. `esc12_p1.png` / PDF: marca solo en «Inferior».
- Ítem de otro paciente: POST rechazado 422 «El procedimiento no pertenece al paciente.» (nivel API; la UI solo lista ítems del paciente).
- Backend: `ArchSuggestionFromPlanItemTest` (5 tests: dientes 16/26/36/46, ítem sin diente, ítem ajeno / sin historia / inexistente,
  sin confirmar = 422 y BORRADOR, confirmar + auditoría + emisión, asistente 403).
## Escenario 13 — comparación visual (e13/)
`comparar_pdf.py` (reproducible), `base_fresco/` (LibreOffice desde los DOCX originales de solo lectura, SHA verificados),
`pdf/` (base + emitido + firmado), `comparacion/<label>_p<N>.png` (base | final | diferencias) e `_informe.json`, `resumen_regiones.txt`.
Páginas sin campos: diferencia 0 px y 0 palabras base ausentes/movidas. Las regiones cambiadas son solo: N.º HC, datos de paciente y
profesional, campos D1 en línea, marcas D2, fechas y bloques de firma. Limitación: la base es LibreOffice, no certifica fidelidad con Word.
## Responsive (responsive/) — mediciones en el informe final del turno.
