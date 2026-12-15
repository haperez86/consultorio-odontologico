# Cierre V17 / D1 / D2 — corrida en Chrome (datos sintéticos, BD aislada `sonrisa_v17_chrome`, backend 8082, UI 4300)

Contenido privado (formatos de la clínica): NO subir a Git.

| N.º | Escenario | Formato | Resultado | Evidencia |
|---|---|---|---|---|
| 1 | Adulto sin representante, firma paciente + odontólogo | CONDUCTOS | PASS | pdf/esc01_*, render/c1_* |
| 2 | Adulto con testigo, «Otro» con descripción, exclusivas | ORTODONCIA | PASS | pdf/esc02_*, render/o2_* |
| 3 | Menor + representante legal (D1 con datos del representante) | CONDUCTOS | PASS | pdf/esc03_*, render/m3_* |
| 4 | HC heredada NULL, asignación física/automática, confirmación explícita | — | PASS | capturas/ |
| 5 | Duplicados rechazados («h-4521»); asistente sin acceso a la historia («Sin acceso») | — | PASS | capturas/ |
| 6 | Emisión bloqueada con número requerido y ausente (mensaje visible tras D-1) | CONDUCTOS | PASS | capturas/…28.jpg |
| 7 | Emisión permitida con formato que no exige número | sintético | PASS | capturas/…27.jpg |
| 8 | Selecciones incompletas bloquean emisión; nada preseleccionado | ORTODONCIA | PASS | capturas/…20.jpg |
| 9 | D1 con nombres demasiado largos → «no caben» | CONDUCTOS | PASS | capturas/…29.jpg |
| 10 | Firmas e integridad (SHA-256 BD = PDF descargado, 3 docs) | ambos | PASS | db_hashes.txt vs `sha256sum` |
| 11 | Responsive 360/390/768/1266: selecciones y asignación de HC | — | PASS tras fix | capturas/…21-25.jpg |
| 12 | Sugerencia de arcada con confirmación explícita | — | **PENDIENTE** (solo spec frontend; no alcanzable por UI sin ítem de plan de tratamiento) | — |
| 13 | Comparación visual original vs final | ambos | PARCIAL: inspección visual del final + prueba automatizada de píxeles (solo cambian marcas) | render/ |

Hashes (BD == archivo): issued/final de los 3 documentos coinciden.
Defectos: D-1 (aviso 422 no visible), D-2 («Otro::»), D-3 (botones 41 px en selecciones), D-4 (radios/inputs <44 px en asignación HC). Corregidos y re-verificados.
