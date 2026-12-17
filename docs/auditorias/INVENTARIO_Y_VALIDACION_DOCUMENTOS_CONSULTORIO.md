# Inventario y validación técnica de los formatos documentales del consultorio

Fecha: 2026-12-17 · Rama `feat/documents-professional-link` (HEAD `0f473e0`) · Solo datos sintéticos; los originales no se modificaron.
Complementa `CIERRE_MODULO_DOCUMENTOS.md` (Resinas).

## 1. Ubicación y alcance

- `C:\Users\haper\Downloads Resinas` y `C:\Users\haper\Downloads\Resinas` **no existen**. Los formatos están sueltos en `C:\Users\haper\Downloads\` (carpeta personal: solo se inspeccionaron los DOCX odontológicos; no se abrieron ni listaron otros archivos con fines de análisis).
- Existen otros formatos del consultorio fuera del alcance pedido, **no procesados**: ACLARAMIENTO, ANESTESIA, CARILLAS ESTETICAS, CORONA FIJAS, PACIENTE CRONICO, PACIENTE PEDIATRICO, PROTESIS TOTAL REMOVIBLE, PULPECTOMIA, PULPOTOMIA, TRATAMIENTO DE CONDUCTOS (DOCX y un ZIP). Candidatos para ampliar el catálogo.
- No hay versiones duplicadas de los cinco documentos pedidos. No se encontró ningún PDF de referencia exportado desde Word.

## 2. Tabla resumen

| Documento | Encontrado | Formato | Clasificación | Conversión PDF | Campos | Firmas | Estado |
|---|---|---|---|---|---|---|---|
| Resinas | Sí | DOCX 297 925 B, A4 | Consentimiento de procedimiento | 4 págs. OK (tabla final partida entre págs. 3-4) | Importador con falsos positivos; mapa propio de 23 campos válido solo en copia ajustada | Áreas 276×14 pt: **no cumple** (mín. 60×24) | Borrador no firmable sin ajuste aprobado (ver informe de cierre) |
| Prótesis Parcial Removible | Sí | DOCX 306 115 B, Carta | Consentimiento de procedimiento | 5 págs. OK; caja de testigo recortada en pág. 5 | 17 detectados, ~8 espurios | Área medida por el sistema 161×14 pt: **no cumple** | Borrador `VAL_INV_PPR` (sin mapa); requiere ajuste |
| Ortodoncia | Sí | DOCX 344 297 B, Carta | Consentimiento de tratamiento | 6 págs. OK, limpia | 28 detectados, ~17 espurios (13 «Comprendo que…», 3 «Firma») | Mapa de referencia existente se **adjuntó sin error** (3 firmas, 17 campos) | Borrador `VAL_INV_ORTODONCIA` con mapa; el más compatible |
| Exodoncia | Sí | DOCX 314 600 B, Carta | Consentimiento de procedimiento | 4 págs. OK | 14 detectados, 3 espurios | Prueba de mapa: **inconclusa** (área calculada −27×40 pt) | Borrador `VAL_INV_EXODONCIA` (sin mapa); requiere mapa dedicado y revisión de maquetación |
| Historia Odontológica | Sí | DOCX 1 448 091 B, Carta | Historia clínica / formulario clínico | Convertida a 2 págs. antes de detectar el problema | No evaluados | **Contiene firma manuscrita real y datos del profesional pre-impresos** | **Excluida de pruebas**: requiere plantilla vacía o copia anonimizada |

SHA-256 de los originales: ver §3 (hashes completos). Los originales de Exodoncia, Ortodoncia, PPR e Historia se volvieron a hashear al terminar y coinciden con los del inicio.

## 3. Detalle por documento

Hashes completos: Exodoncia `731a8990823026cf820b1171e2bfb71954875993296301a7df16ddc7ad120a2e` · Historia `97669c8b2efc14d139f439d8ecb07c6144bebdd033a46255438bb107da7d3d33` · Ortodoncia `4823528256084d2f298968b1cde4145cdad55d6451d7425cceb8c93ccdfa2630` · PPR `7b7f2b2d9ec5b8f692814ebb4b7759f0113a3022c5a820ba8ebfea087c8cce52` · Resinas `62e85d96878a18ab177d318afc2ee1ec0b430abfb9ccaff54d2d1ffaca47e4cf`.

**Características comunes (los 5 DOCX):** editables, sin controles de contenido ni campos de formulario Word, sin protección de documento; los blancos son líneas/guiones bajos o cuadros de texto. Todos llevan marca de agua/logo de la doctora como imagen. No se hallaron datos de pacientes (sin números largos, correos ni teléfonos) en ninguno de los cuatro nuevos. Resinas es A4; los otros cuatro, Carta.

| | Págs. PDF | Tablas | Dibujos/cuadros de texto | Encabezados/pies |
|---|---|---|---|---|
| Resinas | 4 | 1 | 14 / 26 | 3 / 0 |
| PPR | 5 | 1 | 23 / 54 | 3 / 3 |
| Ortodoncia | 6 | 2 | 32 / 46 | 3 / 0 |
| Exodoncia | 4 | 1 | 30 / 58 | 3 / 0 |
| Historia | 2 | 2 | 3 / 0 | 3 / 0 |

Los títulos aparecen duplicados al extraer texto por el contenido alternativo de los cuadros de texto de Word: es un artefacto de lectura, no un defecto del documento.

### 3.1 Prótesis Parcial Removible
- **Conversión:** conserva logo, marca de agua, secciones y tabla final FECHA/PROCEDIMIENTO/DIENTE/FIRMA PACIENTE. En la pág. 5 el recuadro del testigo queda **recortado** (se pierde el borde y parte de la línea «Documento»).
- **Importador:** acierta datos del paciente, registro profesional, clasificación del edentulismo, dientes pilares y ausentes, diagnóstico. Errores: `historia_clinica_n` queda como campo manual en vez de número de historia; ~8 campos espurios que son frases del texto legal («Comprendo que…»); firmante DENTIST con título tomado de varias etiquetas pegadas («Nombre: Registro profesional: Firma: Fecha:»).
- **Firmas:** bloques apilados (paciente, odontólogo, testigo opcional). El validador del sistema midió 161×14 pt: no cumple 60×24.
- **Fechas:** `Fecha: __/__/__` segmentadas (no rellenables hoy).

### 3.2 Ortodoncia
- **Conversión:** 6 págs. sin pérdidas visibles; bloque de firmas en tres columnas y tabla de controles (FECHA/PROCEDIMIENTO/ALAMBRE/FIRMA PACIENTE) completa.
- **Importador:** 28 campos; reales: datos del paciente, registro, especialidad, diagnóstico ortodóncico, clase molar, dientes comprometidos. Espurios: 13 «Comprendo que…», 3 `firma`, y `ortodoncia_fija_convencional_otro` (la etiqueta contiene el glifo ■ de una casilla). Solo sugiere firmante PATIENT (falta ORTODONCISTA y testigo).
- **Sistema:** el mapa de referencia existente (`Experimento_Fase0/fieldmaps/ORTODONCIA.fieldmap.json`; el DOCX de esa carpeta es idéntico al de Descargas por hash) se adjuntó al borrador: 17 campos, 3 firmas, PDF base congelable. **Las áreas de firma cumplen el mínimo del sistema.**

### 3.3 Exodoncia
- **Conversión:** 4 págs.; selector de arcada (casillas ■ Superior/Inferior), cuadrantes y diagnósticos conservados. Los bloques de firma son cuadros de texto con etiquetas sin línea de firma dibujada.
- **Importador:** 14 campos; reales: paciente, registro, cuadrante, diente(s), diagnósticos clínico y radiográfico, motivo de la exodoncia, fecha. Espurios: 3 frases legales. No detecta la arcada como selección. Sugiere PATIENT («4 lugares») y testigo.
- **Firmas:** una prueba con un mapa mínimo de firmas dio un área de −27×40 pt, es decir, el cálculo no es válido para esta maquetación. **Conclusión inconclusa**: requiere un mapa dedicado y, probablemente, definir con la clínica dónde se firma.

### 3.4 Historia Odontológica
- **Clasificación:** formulario clínico (`HISTORY_FORM`): datos del paciente, motivo de consulta, anamnesis con casillas SÍ/NO, examen físico, odontograma como **imagen**, diagnóstico y plan.
- **Hallazgo de protección de datos:** la pág. 2 incluye una **firma manuscrita escaneada** y nombre, cargo y número de identificación del profesional pre-impresos. Por la regla acordada: no se copian esos datos, **no se subió al sistema, no se realizaron pruebas** y se eliminó la captura de esa página. La conversión a PDF (2 págs.) se hizo en una carpeta temporal antes de detectarlo y esas copias se borraron; solo se conserva la pág. 1 en blanco.
- **Pendiente:** el consultorio debe aportar una plantilla vacía sin firma ni identificación pre-impresa. Si se decide que esa identificación forma parte del formato, debe aprobarla el consultorio (ver H-03).
- **Decisión de producto:** el sistema ya tiene módulos de anamnesis y odontograma estructurados; si este formulario es la historia principal o uno complementario lo define la clínica.

## 4. Pruebas ejecutadas

- Inventario, extracción de estructura y escaneo de datos personales de los 5 DOCX (copias en carpeta temporal; originales intactos por hash).
- Conversión DOCX→PDF con el LibreOffice del proyecto (26.8.3.1) de 4 formatos; render de páginas para revisión visual (evidencias en `C:\Users\haper\Documents\Manual_Sonrisa\Documentos_Cierre\inventario\`, fuera de Git).
- Carga como **borrador** de los 3 consentimientos nuevos (copias sin modificar) y revisión del análisis del importador.
- Adjuntar el mapa de referencia de Ortodoncia (OK) y mapas mínimos de firma a Exodoncia y PPR (rechazados por el validador).
- **No se ejecutó el ciclo emisión → firma → PDF final** con estos tres: exigiría aprobar y activar la plantilla, y lo pediste expresamente sin aprobar ni activar. El ciclo completo ya está validado con una copia de Resinas (informe de cierre). Ortodoncia es el mejor candidato para la siguiente ronda, una vez la clínica autorice una versión de prueba aprobable.
- No se compararon contra Word (no hay PDF de Word) ni se probó en móvil.

Registros creados en `sonrisa_dev` (todos BORRADOR, sin aprobar ni activar, sin documentos emitidos): `VAL_INV_EXODONCIA`, `VAL_INV_ORTODONCIA` (con mapa), `VAL_INV_PPR`.

## 5. Defectos y limitaciones encontrados

1. Importador estructurado: genera campos a partir de frases del texto legal («Comprendo que…», «Entiendo que…») y de las palabras «Firma»; no reconoce el número de historia en PPR; el título del firmante DENTIST en PPR concatena etiquetas; el glifo ■ entra en una etiqueta de campo. (Ya conocido como D1 en Resinas; se confirma en los otros formatos.)
2. Fechas segmentadas `__/__/__` no rellenables en todos los formatos.
3. Áreas de firma por debajo de 60×24 pt en PPR (14 pt de alto) y Resinas; Exodoncia sin medición válida.
4. Recorte del recuadro del testigo en la conversión de PPR.
5. La tabla de controles al final de cada formato (FECHA/PROCEDIMIENTO/…FIRMA PACIENTE) no tiene campos ni firma definidos en el sistema.

No se corrigió ningún defecto de código en esta fase.

## 6. Recomendaciones (sin aplicar)

- Ortodoncia: usarlo como primer formato nuevo; requiere solo la decisión de aprobar su versión.
- PPR y Resinas: ampliar el espacio de firma (≥ 60×24 pt) en el original, previa aprobación de la clínica.
- Exodoncia: definir con la clínica el bloque de firma (líneas) y construir su mapa.
- Historia Odontológica: obtener plantilla vacía antes de cualquier prueba.
- Mejorar el importador para ignorar frases «Comprendo que…» y glifos de casilla (cambio de código separado).

## 7. Decisiones reservadas al consultorio

1. Qué documento es la historia clínica principal y cuál es complementario (Historia Odontológica vs. módulos estructurados).
2. Si la identificación y firma del profesional pueden ir pre-impresas en un formato.
3. Ampliación de espacios de firma y cualquier cambio de maquetación (PPR, Resinas, Exodoncia).
4. Textos legales, obligatoriedad del testigo, firmas requeridas y campos clínicos obligatorios por formato.
5. Formato definitivo de fechas.
6. Qué plantillas quedan oficialmente aprobadas y activas.
7. Aportar PDF exportado desde Word para comparar fidelidad, y cuáles de los otros 10 formatos entran al catálogo.

## 8. Estado de Git

Sin commits, push, merge, PR ni despliegues en esta fase. Este informe queda sin seguimiento.
