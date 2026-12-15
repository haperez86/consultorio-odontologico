# Escenario 1 — sugerencia de arcada (Chrome, base sonrisa_v19, datos sintéticos)
Paciente DEV-V19-0006; ítem de plan 'Conducto sintético diente 36' (diente 36 → arcada Inferior).

Observado en la UI (lectura del DOM en cada paso):
1. Borrador creado con el ítem vinculado: 'Sugerido desde la historia clínica: Inferior — confirmar'; Superior=false, Inferior=false (nada marcado).
2. Tras 'Usar sugerencia': Inferior=true pero estado 'Cambios sin confirmar'; botón 'Emitir documento' deshabilitado; aviso 'Faltan selecciones clínicas por confirmar para poder emitir.'
3. Tras 'Confirmar selección': estado 'Confirmado'; botón de emitir habilitado.
4. Emisión: documento 'Pendiente de firma'; aparece 'Descargar copia diligenciada'.
5. PDF emitido (pdf/CONDUCTOS_arcada_ui_issued.pdf): solo 'Inferior' lleva marca (pdf/CONDUCTOS_arcada_ui_recorte_arcada.png); contraste con el documento del menor, donde solo 'Superior' está marcada (pdf/CONDUCTOS_menor_ui_recorte_arcada_superior.png).

Ítem de otro paciente / inexistente (API, el selector de la UI solo ofrece ítems propios):
- POST /api/patient-documents con el ítem de DEV-V19-0001 para DEV-V19-0006 -> 422 'El procedimiento no pertenece al paciente.'
- ítem inexistente -> 422 mismo mensaje. Documentos del paciente 0006 tras ambos rechazos: 1 (solo el emitido).

Hashes (BD):
unsigned | 8d05f7d3dbfe5677c1338f682595a466a9f7b93ed3e273e683b6769a226b11f8
filled_copy | 8d05f7d3dbfe5677c1338f682595a466a9f7b93ed3e273e683b6769a226b11f8

Nota: las capturas de pantalla de Chrome no se pueden volcar a disco con la herramienta usada; el registro de cada paso son las lecturas del DOM anteriores y los recortes del PDF.
