# Experimento de ubicación V20 — ORTODONCIA (cinco datos clínicos)

> **CANDIDATO NO APROBADO; no sustituye la plantilla vigente.** Experimento técnico con datos 100 % sintéticos. La aprobación del formato y del espacio máximo es decisión pendiente de la clínica. No se modificó ni sustituyó ningún DOCX ni mapa original.

## Qué se probó
Si las cinco etiquetas del formato real ORTODONCIA reciben valores impresos con el motor V18 (localizador por etiqueta + `FieldFiller`). Base: copias de `ORTODONCIA.docx` y `ORTODONCIA.fieldmap.json` (SHA-256 del DOCX original `4823528256084d2f…`, idéntico antes y después). Mapa candidato: `ORTODONCIA.fieldmap.CANDIDATO_NO_APROBADO.json` = los 20 campos y 2 selecciones originales sin tocar + 5 campos (`orthodontic_diagnosis`, `skeletal_class`, `molar_class`, `involved_teeth`, `estimated_treatment_time`; sección «TRATAMIENTO A REALIZAR», ocurrencia 1, source `CLINICAL_RECORD`, participant `PROFESSIONAL`, required true). Prueba: `OrthodonticsMapCandidateExperimentTest` (se omite sin `SONRISA_PRIVATE_DOCX_DIR` / LibreOffice).

## Hallazgos del PDF base (LibreOffice, 6 páginas)
- Las cinco etiquetas están en la **página 1, sección «TRATAMIENTO A REALIZAR»**, **cada una en su propia fila** (filas a 17 pt de separación), no en una sola línea de texto; cada una tiene su raya dibujada (tipo LINE, sin ampliar).
- Ocurrencias con dos puntos: exactamente 1 por etiqueta (el localizador es inequívoco). Sin dos puntos aparecen «Diagnóstico ortodóncico.» ×2 y «tiempo estimado de tratamiento» ×1 en viñetas de texto legal: no interfieren.
- Saltos de línea: el motor escribe **una sola línea**, sin ajuste; un `\n` dentro del valor se imprime como espacio. Un valor que no cabe se rechaza (DOES_NOT_FIT, 422 «…no cabe…») sin cortarlo ni dejar documento parcial.

## Espacio medido por campo (hasta x = 352 pt)
| Campo | Espacio útil (pt) | Prosa española a 10 pt | Prosa al piso de 7 pt | Peor caso «M…» (7 pt) |
|---|---|---|---|---|
| orthodontic_diagnosis | 188,6 | 43 | 61 | 32 |
| skeletal_class | 219,7 | 49 | 70 | 37 |
| molar_class | 239,3 | 54 | 77 | 41 |
| involved_teeth | 190,2 | 43 | 61 | 32 |
| estimated_treatment_time | 153,7 | 36 | 49 | 26 |

- El motor reduce la letra de 10 a 7 pt antes de rechazar; el cuerpo del formato es de 9 pt, de modo que a 7 pt el valor se ve más pequeño que el texto. Cifras «a 10 pt» = sin reducción.
- Dientes FDI: caben 16 piezas («18, 17, … 28», 62 caracteres); las 32 no caben.
- «No aplica: <explicación>»: la explicación cabe hasta **50** caracteres (clase esqueletal) y **56** (clase molar) en prosa; en el peor caso («M») 21 y 24.

## `printed-max-chars` propuesto: **40**
El valor provisional actual (60) **excede** el espacio real de la clase esqueletal (50 caracteres de prosa tras «No aplica: »). 40 deja ~20 % de margen sobre el espacio más estrecho (50) para letras anchas y no obliga a letra de 7 pt en el caso normal (a 10 pt caben 38 en esqueletal tras el prefijo). El motor sigue siendo la protección final (rechaza lo que no cabe). Es una propuesta técnica; el límite definitivo lo decide la clínica.

## Colisiones y fidelidad visual
Con valores cortos y con valores largos (verificado en la prueba):
- Páginas: 6 = 6. Todo el texto original conserva posición (x, y) idéntica.
- Ningún valor impreso se solapa con texto original ni con otro valor; todos quedan dentro de su raya.
- Comparación de píxeles (100 DPI) contra el PDF de línea base emitido con el mapa original: los cambios están **solo** dentro de las cinco rayas (2292 px con valores cortos; 5977 px con largos); **0 píxeles fuera** en las 6 páginas.
- Herramienta: Python 3.12 real está disponible, pero no se usó `tools/comparar_pdf.py`; la comparación se hizo con las clases del motor (GeometryExtractor, PDFBox).
- PDFs sintéticos de comparación en esta carpeta (ignorados por `.gitignore`): `a_linea_base_mapa_original.pdf`, `b_candidato_valores_cortos.pdf`, `c_candidato_valores_al_maximo_y_no_aplica.pdf`, `c2_candidato_no_aplica.pdf`.

## Conclusión
El mapa candidato **funciona con el DOCX actual sin necesidad de un DOCX nuevo** para el uso previsto (valores cortos, explicación ≤ 40). Solo haría falta ampliar el espacio (versión nueva aprobada por la clínica) si se quieren diagnósticos o tiempos más largos: el campo más estrecho es «Tiempo estimado de tratamiento» (36 caracteres a 10 pt). No se creó DOCX candidato.

## Decisión pendiente de la clínica
Aprobar o rechazar el mapa candidato y el formato; fijar el máximo de caracteres definitivo; decidir si acepta letra reducida (hasta 7 pt) o exige 10 pt; decidir si se amplían las rayas.
