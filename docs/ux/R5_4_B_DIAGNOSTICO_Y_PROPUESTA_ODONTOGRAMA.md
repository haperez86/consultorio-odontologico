# R5.4-B: diagnóstico y propuesta del odontograma

Fecha: 2026-12-24. Estado: **propuesta, pendiente de validación del odontólogo y de aprobación. No hay implementación.**
Requisitos: RF-024, RF-025, RF-041 y CA-08 (v1.0). Consulta clínica: [`R5_4_B_VALIDACION_CLINICA_ODONTOGRAMA.md`](R5_4_B_VALIDACION_CLINICA_ODONTOGRAMA.md).

## Lo esencial

- A 1024 px el odontograma no se puede leer. Se confirmaron las medidas anteriores.
- La propuesta llega a 14 px en números y 12 px en códigos en todos los anchos, sin desplazamiento lateral.
- La inspección encontró tres problemas que no son de tamaño: la leyenda no coincide con el dibujo, una pieza muestra un solo registro de pieza completa, y «sin hallazgos» se usa con dos sentidos.

## 1. Diagnóstico visual actual

| ID | Problema | Evidencia |
|---|---|---|
| B-01 | Ilegible a 1024 px: menú y panel lateral dejan 358 px para 16 columnas | `actual-adulta-1024` |
| B-02 | Códigos por debajo de 12 px en todos los anchos | Tabla del punto 3 |
| B-03 | En móvil y tablet, entre 10 y 22 piezas quedan ocultas a los lados | `actual-adulta-320`, `-375`, `-768` |
| B-04 | **La leyenda no coincide con el dibujo.** Muestra una trama para las 11 condiciones. En pieza completa el dibujo usa marco de color y código, sin trama | `condiciones-todas` |
| B-05 | La selección usa el mismo dorado que Corona y Tratamiento de conductos | `actual-pieza-1024` |
| B-06 | El código toca el número en la arcada inferior | `actual-adulta-1440` |

## 2. Diagnóstico funcional

| Elemento | Situación |
|---|---|
| Componentes | `odontogram` (dibujo), `odontogram-patterns` (tramas), `tooth-detail` (figura ampliada), `odontogram-section` (carga, formulario e historial) |
| Archivos | En `frontend/src/app/features/clinical/odontogram/`: `.ts`, `.html` y `.scss` de los anteriores, `odontogram.models.ts`, `odontogram.api.ts` y `odontogram-tones.scss` |
| Lectura | Condiciones, estado por dentición e historial por pieza |
| Escritura | Una sola operación: registrar un hallazgo en una atención abierta. No existe editar ni borrar |
| Selección | Clic o toque en pieza o superficie; en la figura ampliada; en el campo «Superficie» |
| Teclado | Flechas, Inicio, Fin, Enter y las letras M, D, V, L y O |
| Accesibilidad | Cada pieza y superficie tiene nombre accesible |

**Reglas del servidor que condicionan el diseño** (`OdontogramService`, migración V12):

- Hay un registro vigente por pieza y superficie, y **uno por pieza completa**. El nuevo reemplaza al anterior, que pasa al historial.
- Un registro de pieza completa no reemplaza los de superficie. Una pieza ausente puede conservar caries vigentes.
- Consecuencia **B-07**: tratamiento de conductos y corona no pueden verse a la vez en la misma pieza. Cambiarlo requiere backend y no está autorizado.

**R5.4-A y A2 se conservan:** superficie correcta en el formulario, formulario por pieza, cargas que no afirman ausencia, protección de cambios y avisos de guardado.

## 3. Mediciones actuales

Píxeles reales, medidos en Chrome con datos ficticios.

| Ancho | Pieza | Número | Código | Superficie lateral | Piezas visibles |
|---|---|---|---|---|---|
| 320 | 45,3 | 12,5 | 8,5 | 13,6 | 10 de 32 |
| 375 | 45,3 | 12,5 | 8,5 | 13,6 | 12 de 32 |
| 768 | 45,3 | 12,5 | 8,5 | 13,6 | 22 de 32 |
| **1024** | **17,5** | **4,8** | **3,3** | **5,3** | 32 de 32 |
| 1440 | 38,9 | 10,7 | 7,3 | 11,7 | 32 de 32 |

Dentición temporal a 1024 px: número de 7,6 y código de 5,2. La figura ampliada mide 240 px, con superficies laterales de 72 px.

## 4. Problemas de legibilidad

El dibujo se escala completo: si falta ancho, se reducen también los textos. No hay mínimos. El contraste no es la causa: los códigos tienen entre 5,3:1 y 15,1:1 sobre su fondo.

## 5. Las once condiciones

Fuente: tabla `tooth_condition` (V12) y `odontogram.models.ts`. **Todas están implementadas y marcadas como no validadas.**

| Identificador | Nombre | Categoría | Ámbito | Estado |
|---|---|---|---|---|
| `SANO` | Sin hallazgos | Estado | Pieza o superficie | Pendiente de aclaración |
| `CARIES` | Caries | Hallazgo | Superficie | Pendiente de validación |
| `FRACTURA` | Fractura | Hallazgo | Pieza o superficie | Pendiente de validación |
| `RESTO_RADICULAR` | Resto radicular | Hallazgo | Pieza | Pendiente de validación |
| `AUSENTE` | Ausente | Estado | Pieza | Pendiente de aclaración |
| `EXTRACCION_INDICADA` | Extracción indicada | Hallazgo | Pieza | Pendiente de validación |
| `OBTURACION` | Obturación / restauración | Procedimiento | Superficie | Pendiente de aclaración |
| `SELLANTE` | Sellante | Procedimiento | Superficie | Pendiente de aclaración |
| `ENDODONCIA` | Tratamiento de conductos | Procedimiento | Pieza | Pendiente de aclaración |
| `CORONA` | Corona | Procedimiento | Pieza | Pendiente de aclaración |
| `IMPLANTE` | Implante | Procedimiento | Pieza | Pendiente de aclaración |

**No existe una descripción clínica documentada de ninguna.** Solo están el nombre y la categoría, y la categoría no se muestra en pantalla. La pregunta concreta de cada condición está en el documento de validación, sección A.

### Discrepancias

| Tema | Documentación | Código |
|---|---|---|
| Nomenclatura | RF-025 pide un sistema configurable, con FDI como propuesta | Solo FDI, fijo |
| Procedimientos | RF-041 pide relacionarlos con el odontograma | Registrar un procedimiento no cambia el odontograma |
| «Sin hallazgos» | Es una condición que se registra | También es el texto accesible de una pieza **sin registro** (B-08). La pantalla sí distingue ambos |
| Realizado o indicado | Sin definir | Los cinco procedimientos no lo distinguen |

## 6. Símbolos existentes

| Código | Color | Trama en superficie y leyenda | En pieza completa |
|---|---|---|---|
| OK | Verde | Fondo liso | Marco y código |
| CA | Rojo | Diagonal | No aplica |
| FR | Ocre | Cruzada | Marco y código |
| RR | Negro | Vertical, solo en leyenda | Marco y código |
| AU | Gris | Cruzada, solo en leyenda | Marco discontinuo, equis y código |
| EX | Rojo | Vertical, solo en leyenda | Marco y código |
| OB | Azul | Puntos | No aplica |
| SE | Verde | Puntos | No aplica |
| EN | Dorado oscuro | Diagonal inversa, solo en leyenda | Marco y código |
| CO | Dorado oscuro | Horizontal, solo en leyenda | Marco y código |
| IM | Azul | Horizontal, solo en leyenda | Marco y código |

Sin color, las condiciones de pieza completa se distinguen **solo por las dos letras**, salvo «Ausente» (`propuesta-sin-color-1440`). Por eso el código debe ser legible siempre. La propuesta no cambia ningún símbolo, color, trama ni código.

## 7. Propuesta de escritorio

`propuesta-adulta-1440`. Arcadas completas a todo el ancho, con línea media y lateralidad. El detalle de la pieza pasa de la derecha a **debajo del dibujo**: es lo que libera el ancho.

## 8. Propuesta de tablet

`propuesta-adulta-1024` y `-768`. Cuatro cuadrantes de ocho piezas en una fila. El detalle se abre en la hoja que ya existe. A 1024 px esto cambia: hoy el detalle es un panel lateral.

## 9. Propuesta de móvil

`propuesta-adulta-375` y `-320`. Los mismos cuadrantes, en dos filas de cuatro. La leyenda queda plegada.

| Medida | 320 | 375 | 768 | 1024 | 1440 |
|---|---|---|---|---|---|
| Pieza | 57 | 66 | 66 | 66 | 62 |
| Número | 14 | 14 | 14 | 14 | 14 |
| Código | 12 | 12 | 12 | 12 | 12 |
| Superficie lateral | 17,1 | 19,8 | 19,8 | 19,8 | 18,6 |
| Desplazamiento lateral | No | No | No | No | No |

## 10. Distribución de cuadrantes

Decide el ancho disponible, no el tipo de dispositivo: arcada completa cuando cada pieza dispone de unos 62 px.

| | Arcadas completas | Cuadrantes |
|---|---|---|
| Continuidad 11/21 y 41/31 | Se conserva | **Se pierde** |
| Comparar ambos lados | De un vistazo | Hay que recorrer la página |
| Lectura por debajo de unos 1.040 px disponibles | Piezas de 38 px y superficies sin código a 1024 px | 14 y 12 px |
| Altura | Menor | Mayor |

**Consecuencias de separar 11/21 y 41/31.** Comparar los incisivos centrales exige mirar dos bloques, y es más fácil confundir el lado. Para compensar, cada bloque lleva el nombre del cuadrante y «Línea media: 11 | 21». El esquema de cuatro posiciones reproduce la boca vista de frente y sirve para ir a cada cuadrante. **Que esto baste es una decisión del odontólogo.**

`propuesta-alternativa-arcada-completa-1024` muestra la otra opción. Sus controles miden 38 px de ancho, por debajo de 44.

## 11. Numeración FDI

Sin cambios: 18–11, 21–28, 48–41 y 31–38; temporal 55–51, 61–65, 85–81 y 71–75. El número seleccionado se invierte a blanco sobre negro, para no depender del marco, que en «Resto radicular» también es negro.

## 12. Selección de superficies

1. Se elige la pieza en el dibujo. Su número y su borde quedan marcados.
2. El detalle muestra la figura ampliada, con los nombres completos alrededor.
3. Se elige la superficie en la figura o en el campo «Superficie». Ambos ya existen.
4. «Estado actual» marca la fila elegida.
5. El formulario repite la pieza en su título, y conserva el guardado y los avisos actuales (`propuesta-estados-guardado`).
6. El historial aparece en el mismo detalle.

**Excepción declarada:** en el dibujo general las superficies laterales miden de 16 a 20 px, menos de 44. La figura ampliada las ofrece a 60 px, y el campo «Superficie» es otra vía. Tocar una superficie en el dibujo general seguiría funcionando como hoy.

## 13. Casos especiales

| Caso | ¿Existe hoy? | Propuesta |
|---|---|---|
| Pieza ausente con registros | Sí | Opciones A y B, a decisión clínica. Se conserva A hasta tener respuesta |
| Pieza sin registro | Sí | Sin marcas y texto «Sin registro», también para lector de pantalla |
| Pieza revisada y sana | Sí | Marco verde y OK |
| Varios hallazgos | Sí | Cada superficie con su código y lista en el detalle |
| Dos registros de pieza completa | **No** (B-07) | Requiere decisión clínica y backend |
| Dentición mixta en una vista | No | Pregunta clínica |
| Supernumerarios, raíz o cuello | No | No se proponen. Raíz y cuello se consultan |
| Respuesta incompleta del servidor | Sí | Se mantiene como error, nunca como ausencia |

Con la opción A, la equis cruza los códigos de superficie y resta lectura en el dibujo pequeño. El detalle los muestra en texto.

## 14. Dentición temporal

Ya está soportada: 20 piezas. Con cinco columnas por lado, la arcada completa cabe desde 1024 px, así que ahí **no se separan 51 y 61, ni 81 y 71**. A 768 y 375 px se usan cuadrantes de cinco en una fila; a 320 px, en filas de tres y dos.

## 15. Accesibilidad

| Comprobación | Resultado en las maquetas |
|---|---|
| Números y códigos | 14 y 12 px |
| Controles | 57×100 px como mínimo en piezas adultas y 54×97 en temporales |
| Contraste de códigos | 5,3:1 a 15,1:1 |
| Línea entre superficies | 3,7:1 |
| Foco visible | Sí (`propuesta-foco-teclado-1440`) |
| Sin color | Código siempre presente (`propuesta-sin-color-1440`) |
| Página sin desborde lateral | Sí, en los cinco anchos |

La lista «Piezas con registro» ofrece otra forma de llegar a cada pieza. En cuadrantes hay que decidir qué hacen las flechas arriba y abajo, que hoy saltan a la otra arcada. Cumplir medidas no demuestra que se lea bien: falta comprobarlo con el odontólogo y en dispositivos reales.

## 16. Capturas y maquetas

Carpeta [`capturas-r5-4-b-propuesta/`](capturas-r5-4-b-propuesta/): 74 imágenes. Anchos: 320×568, 375×812, 768×1024, 1024×768 y 1440×900. Las maquetas muestran la página completa.

| Escenario | Archivo | Anchos | Requiere validación |
|---|---|---|---|
| Estado actual | `actual-adulta`, `actual-temporal`, `actual-pieza` | 5 | |
| Símbolos actuales | `condicion-<nombre>` (11) y `condiciones-todas` | | A |
| Arcadas y cuadrantes | `propuesta-adulta` | 5 | B |
| Pieza seleccionada | `propuesta-pieza-seleccionada` | 5 | C |
| Superficie seleccionada | `propuesta-superficie-seleccionada` | 5 | C |
| Varios hallazgos | `propuesta-varios-hallazgos` | 5 | A |
| Pieza sin registro | `propuesta-pieza-sin-registro` | 5 | F |
| Pieza ausente | `propuesta-pieza-ausente` | 5 | D |
| Opciones de pieza ausente | `propuesta-opciones-pieza-ausente` | 375 y 1440 | D |
| Dentición temporal | `propuesta-temporal` | 5 | E |
| Leyenda | `propuesta-leyenda` | 5 | F |
| Alternativa | `propuesta-alternativa-arcada-completa` | 1024 | B |
| Guardado | `propuesta-estados-guardado` | 375 y 1440 | |
| Foco y sin color | `propuesta-foco-teclado`, `propuesta-sin-color` | 1440 | |

Las maquetas se dibujaron sobre la aplicación local en un navegador de prueba, con respuestas simuladas. Usan las tramas y colores reales. No se modificó ningún archivo de la aplicación. «Pieza seleccionada» y «Varios hallazgos» usan la misma pieza 16 y muestran la misma pantalla.

## 17. Componentes que se reutilizarían

`odontogram.models.ts` (geometría, orden y símbolos), `odontogram-patterns`, `tooth-detail`, `odontogram-section` con su formulario, `sn-sheet`, `sn-unsaved-changes`, `ClinicalWrites`, `sn-state`, `sn-notice` y los tokens `--sn-*`. Sin dependencias, servicios ni contratos nuevos.

## 18. Riesgos clínicos

| Riesgo | Mitigación |
|---|---|
| Confundir el lado al separar cuadrantes | Títulos, línea media, esquema y validación |
| Interpretar un procedimiento indicado como realizado | Decisión clínica previa |
| Creer que un registro reemplazado nunca existió | Historial; resolver B-07 |
| Leer «sin hallazgos» donde no hay registro | Corregir el texto accesible (B-08) |
| Pasar por alto registros en una pieza ausente | Opciones A y B |
| Aprobar símbolos solo porque ya existen | Validación condición por condición |

## 19. Preguntas para el odontólogo

Están en el documento de validación. Las cuatro que bloquean son: dos registros en la pieza completa, realizado o indicado, cuadrantes y pieza ausente.

## 20. Decisiones antes de programar

1. Respuesta del odontólogo a las secciones A a F.
2. Aprobación de cuadrantes o de la alternativa a 1024 px.
3. Aprobación de mover el detalle debajo del dibujo en escritorio.
4. Si B-07 debe resolverse, autorización aparte para backend y base de datos.
5. Si cambian nombres o condiciones, autorización aparte: el catálogo vive en la base de datos.

B-01 a B-06 y B-08 se pueden resolver solo en frontend.
