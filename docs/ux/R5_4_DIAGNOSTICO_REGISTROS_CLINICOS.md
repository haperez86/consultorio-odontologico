# R5.4. Registros clínicos: diagnóstico y propuesta

Fecha: 2026-12-24. Estado: **diagnóstico terminado; propuesta pendiente de aprobación. No se implementó nada.**

Alcance: atenciones, evoluciones, planes, odontograma y sus relaciones. RF-023 a RF-029, RF-041, FL-08, CA-07 y CA-08 de la especificación v1.0.

## Lo esencial

- No se encontró mezcla de datos **entre pacientes**.
- Sí hay cuatro defectos reproducidos que pueden dejar un registro **mal ubicado dentro del mismo paciente**: I-01, I-02, I-03 e I-04.
- El odontograma no se puede leer a 1024 px: el número de la pieza mide 4,8 px.
- Solo la atención avisa de cambios sin guardar. Los otros formularios probados pierden el texto en silencio.
- El servidor ya envía varias relaciones que la pantalla no muestra.

### Tipos de evidencia

| Tipo | Cómo se obtuvo | Qué no demuestra |
|---|---|---|
| Funcional | Aplicación local en Chrome con respuestas simuladas | El comportamiento del servidor real |
| Visual | Capturas y medidas a 320, 375, 768, 1024 y 1440 px | La comodidad de uso con pacientes |
| Código | Lectura de Angular, Java y migraciones | Que ocurra en la práctica |
| Clínica | **Ninguna.** Corresponde al odontólogo | |

## 1. Estado de las atenciones

| Función | Estado | Detalle |
|---|---|---|
| Listar y abrir | Implementada | Una sola atención abierta por historia |
| Atención en curso | Implementada | Notas, examen y procedimientos; solo escribe su autor |
| Cierre | Parcial | Funciona, pero la condición se conoce solo tras el rechazo (U-01) |
| Consulta posterior | Implementada | La atención cerrada es inmutable; se aclara con adendas |
| Volver a la lista, al resumen o a la línea de tiempo | Implementada | La atención está en la dirección y resiste recarga y Atrás |
| Relación con la cita | Parcial | El servidor acepta la cita; la pantalla no la envía ni la muestra |

**Condición real de cierre:** motivo y texto en «Procedimientos realizados (resumen)» o en «Hallazgos». Los procedimientos de la lista no cuentan. Después del cierre no se puede modificar.

## 2. Estado de las evoluciones

La evolución no es un registro aparte: es el contenido de una atención.

| Tipo | Se crea en | ¿Se edita? | Relación con la atención | Línea de tiempo |
|---|---|---|---|---|
| Notas y examen | Atención | Sí, hasta el cierre | Confirmada | Como atención |
| Procedimiento | Atención | No | Confirmada | Como avance si toca un ítem del plan |
| Hallazgo | Odontograma | No; uno nuevo reemplaza al anterior | Confirmada | Lleva al odontograma, sin la pieza |
| Diagnóstico | Diagnósticos | Se revisa y conserva historial | Confirmada | Lleva a la lista |
| Adenda | Atención cerrada | No | Confirmada | Enlaza la atención solo si es una adenda de atención |

La pantalla solo crea y muestra adendas de atención. El servidor también las admite para anamnesis, diagnósticos y planes.

## 3. Estado de los planes

| Función | Estado | Detalle |
|---|---|---|
| Crear, consultar y editar | Implementada | Título, objetivo, alternativas y riesgos |
| Ítems con pieza, superficie, servicio y sesiones | Implementada | |
| Estado y avances | Parcial | Cambian solo al registrar procedimientos; la bitácora no dice qué ítem cambió |
| Documentos por ítem | Implementada | |
| Motivo de cancelación | Parcial | Se pide, pero el servidor lo descarta (I-05) |
| Diagnósticos relacionados | No encontrada | No existe en el modelo de datos |
| Etapas | No encontrada | |
| Valor (RF-027) | No encontrada en el plan | |

Un ítem puede figurar «Realizado» con 1 de 3 sesiones: el odontólogo puede marcarlo como completado antes. No es un defecto, pero la pantalla no lo explica.

## 4. Estado del odontograma

SVG propio con numeración FDI, dentición adulta (32 piezas) y temporal (20), cinco superficies por pieza y 11 condiciones **propuestas y sin validar**. Usa color, trama y código de dos letras. Permite teclado e historial por pieza.

| Función | Estado |
|---|---|
| Consultar y registrar hallazgos | Implementada, con defectos I-01 a I-03 |
| Historial por pieza | Implementada |
| Editar o borrar un hallazgo | No existe, por diseño: el historial se conserva |
| Odontograma a una fecha anterior | No encontrada |

Medidas en píxeles reales, dentición adulta:

| Ancho | Pieza | Número | Código | Lateralidad | Piezas visibles sin desplazar |
|---|---|---|---|---|---|
| 320 | 45 | 12,5 | 8,5 | 9,1 | 10 de 32 |
| 375 | 45 | 12,5 | 8,5 | 9,1 | 12 de 32 |
| 768 | 45 | 12,5 | 8,5 | 9,1 | 22 de 32 |
| **1024** | **17,5** | **4,8** | **3,3** | **3,5** | 32 de 32 |
| 1440 | 39 | 10,7 | 7,3 | 7,8 | 32 de 32 |

**Causa a 1024 px:** la ventana activa la distribución de escritorio, pero el menú y el panel de 22 rem dejan solo 342 px para el dibujo. Dentición temporal a 1024 px: número de 7,6 px.

## 5. Componentes inspeccionados

`clinical-record.page`, `encounters-section`, `encounter-panel`, `diagnoses-section`, `plans-section`, `odontogram-section`, `odontogram`, `tooth-detail`, `timeline-section`, `clinical-alerts`, `last-encounters`, `linked-documents`. En el servidor: atenciones, adendas, diagnósticos, planes, odontograma, línea de tiempo y las migraciones V12, V14 y V15.

## 6. Flujos recorridos

Abrir y cerrar atención, registrar procedimiento, crear diagnóstico, plan e ítem, cancelar plan, registrar hallazgo, cambiar dentición, abrir desde la línea de tiempo, cambiar de Ana (PAT-001) a Carlos (PAT-002) con respuestas pendientes, salir por cierre, pestaña, Atrás y recarga, error del servidor, sesión vencida al guardar y acceso por rol.

## 7. Funciones implementadas

Lista, apertura, cierre y consulta de atenciones; notas, examen, procedimientos y adendas de atención; diagnósticos con historial; planes, ítems y documentos por ítem; hallazgos e historial por pieza; línea de tiempo.

## 8. Funciones parciales

Aviso de la condición de cierre; avances y bitácora; motivo de cancelación; destino de la línea de tiempo; relación con cita; adendas de anamnesis, diagnósticos y planes; documento vinculado a una atención (existe en el servidor, no en la creación desde pantalla); protección de cambios.

## 9. Funciones no encontradas

Relación diagnóstico–plan; relación hallazgo–procedimiento; hallazgo–diagnóstico; odontograma a una fecha; etapas y valor del plan; radiografías e imágenes (RF-030, fuera de alcance).

## 10. Funciones no verificables en esta fase

- Escritura y concurrencia contra el servidor real: no se autorizaron escrituras.
- Bloqueo por inactividad sobre estos formularios: se probó en fases anteriores y no se repitió. Sí se probó la sesión vencida.
- Uso táctil en dispositivos físicos y con lector de pantalla.
- Adecuación clínica de condiciones, símbolos y distribución.

## 11 a 14. Problemas encontrados

Prioridad **Crítica: ninguno.** Todos los de esta primera tabla se reprodujeron en Chrome, salvo donde se indica.

### Riesgos de integridad (punto 14)

| ID | Prioridad | Qué ocurre | Evidencia |
|---|---|---|---|
| I-01 | Alta | Al abrir una pieza tocando una superficie, el campo «Superficie» dice «Pieza completa». Se guarda la superficie tocada. En móvil ocurre en cada apertura. | Panel: «Superficie O»; campo: «Pieza completa»; enviado: `surface: O` |
| I-02 | Alta | Al pasar a otra pieza se conservan la condición y las notas de la anterior. | Nota escrita en la 16, guardada en la 26 |
| I-03 | Alta | Con una respuesta lenta, Temporal reemplaza a Adulta: la boca aparece «sin hallazgos» aunque los tenga. | De 8 piezas con registro a 0; la 16 pasa a «sin hallazgos» |
| I-04 | Alta | Con una respuesta lenta, el plan A reemplaza al B ya abierto y las acciones van al A. | Ítem pensado para B enviado al plan A |
| I-05 | Alta | Se pide un motivo de cancelación que no se guarda. | Pantalla y petición en Chrome; descarte comprobado en código Java |
| I-06 | Alta | Hallazgo, diagnóstico, plan, atención nueva, alergia y anamnesis pierden lo escrito sin aviso. | Probado con cierre o pestaña, Atrás y recarga |
| I-07 | Alta | Si se cambia de sección mientras se guarda un hallazgo y el guardado falla, no hay aviso. | Sin alerta tras el error |
| I-08 | Media | «Hallazgo registrado» aparece con el dibujo anterior si falla la recarga. | Pieza 12 sigue «sin hallazgos» |
| I-09 | Media | En listas de diagnósticos y planes, un filtro lento reemplaza al actual. | «Activos» muestra un resuelto; «Todos» dice que no hay planes |
| I-10 | Media | Si falla la lista de condiciones no hay aviso y no se puede registrar. | Lista vacía, sin alerta |
| I-11 | Media | La pieza de un procedimiento es texto libre y no advierte si difiere del ítem vinculado. | Se envió «99»; el rechazo del servidor no se probó |

Formularios que **sí** avisan: notas, examen, procedimiento y adenda de la atención. La recarga pide confirmación nativa en el diseño de R5.1; el navegador automatizado no la mostró en esta prueba.

En ítem del plan, medicamentos, revisión de diagnóstico y motivo de cancelación, el código tampoco tiene protección; no se probaron uno por uno. Ante un error del servidor, diagnóstico, plan y hallazgo conservan el texto.

### Usabilidad (punto 11)

| ID | Prioridad | Qué ocurre |
|---|---|---|
| U-01 | Alta | La condición de cierre solo aparece después de confirmar y ser rechazado. |
| U-02 | Media | «Ir a Plan» y «Ir a Odontograma» no abren el plan ni la pieza. |
| U-03 | Media | El plan abierto no está en la dirección: recarga y Atrás lo pierden. |
| U-04 | Media | La bitácora repite «Ítem agregado» sin nombrarlo, ni enlaza la atención. |
| U-05 | Media | Un procedimiento dice «Vinculado al plan de tratamiento» sin nombrar plan ni ítem. |
| U-06 | Media | Las notas del procedimiento admiten 1000 caracteres en pantalla y 500 en el servidor. |
| U-07 | Media | Registrar un hallazgo o diagnóstico obliga a salir de la atención. |
| U-08 | Baja | Las superficies aparecen solo como letras en los campos de selección. |

### Visuales (punto 12)

| ID | Prioridad | Qué ocurre |
|---|---|---|
| V-01 | Media | Tres botones dorados en la atención en curso. |
| V-02 | Media | El código de la pieza completa toca el número en la arcada inferior (48, 36 y 38). |
| V-03 | Baja | «Abierta», «En curso» y «Activo» usan color y símbolo de advertencia. |
| V-04 | Baja | Tarjetas dentro de bloques y dos formatos de fecha (`3/12/2026` y `03/12/2026`). |

### Responsive y accesibilidad (punto 13)

| ID | Prioridad | Qué ocurre |
|---|---|---|
| R-01 | Alta | Odontograma ilegible a 1024 px. |
| R-02 | Alta | Códigos y lateralidad por debajo de 12 px en todos los anchos; en dentición adulta, también el número a 1440 px. |
| R-03 | Media | En móvil, 20 o más piezas quedan fuera de la vista. |
| R-04 | Media | Superficies de 5 a 14 px. La figura ampliada del panel es la alternativa actual. |

Fuera del odontograma no se encontró desborde de página, texto cortado, controles menores de 44 px, letra menor de 12 px ni contraste menor de 4,5:1.

## 15. Permisos

| Rol | Resultado en pantalla | Servidor (código) |
|---|---|---|
| ADMIN | «Sin acceso», cero peticiones clínicas | Sin permisos clínicos |
| ASSISTANT | «Sin acceso», cero peticiones clínicas | Sin permisos clínicos |
| DENTIST | Accede | Lee, escribe y cierra; solo el autor escribe en su atención |

**Identidad:** todo está en `/pacientes/:id/historia`, protegida por `BY_IDENTITY`. Al cambiar de Ana a Carlos con lecturas o una escritura pendientes no hubo mezcla. Si se crea una ruta nueva, debe llevar la misma marca. No se propone ningún cambio de permisos.

## 16. Relaciones entre módulos

| Relación | Estado | ¿Se muestra? |
|---|---|---|
| Paciente – historia – todos los registros | Confirmada | Sí |
| Atención – notas, examen, procedimiento, adenda | Confirmada | Sí |
| Atención – hallazgo y diagnóstico | Confirmada | Solo desde la atención, sin enlace |
| Procedimiento – ítem del plan | Confirmada, opcional | Sin nombre del plan |
| Avance del plan – atención e ítem | Confirmada | No |
| Documento – ítem del plan | Confirmada, opcional | Sí |
| Documento – atención | Admitida por el servidor | No |
| Cita – atención | Admitida por el servidor | No |
| Diagnóstico – plan | **Ausente** | No debe inferirse |
| Diagnóstico – hallazgo | **Ausente** | No debe inferirse |
| Hallazgo – procedimiento | **Ausente** | No debe inferirse |

Compartir pieza, fecha o atención **no demuestra** una relación clínica.

## 17. Limitaciones del backend

El motivo de cancelación no tiene columna; no existen las relaciones ausentes del punto 16; no hay odontograma por fecha; las adendas de la línea de tiempo no indican su destino salvo las de atención; el plan no tiene valor.

## 18. Capturas

Carpeta [`capturas-r5-4-diagnostico/`](capturas-r5-4-diagnostico/): **190 imágenes**. Son 33 escenarios y 5 maquetas, cada uno a 320×568, 375×812, 768×1024, 1024×768 y 1440×900. Las pantallas sin ventana abierta muestran la página completa. Nombre: `<escenario>-<ancho>.webp`. Datos ficticios.

| Pedido | Archivo |
|---|---|
| Atención en curso | `atencion-en-curso`, `atencion-en-curso-completa` |
| Detalle de atención | `atencion-cerrada`, `atencion-cerrada-completa`, `atencion-textos-largos` |
| Registro de evolución | `procedimiento-registrar`, `adenda-agregar`, `diagnostico-nuevo` |
| Historial de evoluciones | `atenciones-lista`, `linea`, `diagnosticos-historial` |
| Formulario de atención y cierre | `atencion-abrir`, `cierre-confirmar`, `cierre-rechazado` |
| Plan y detalle | `planes-lista`, `plan-detalle`, `planes-solo-lectura` |
| Procedimientos y avances | `plan-item-nuevo`, `plan-cancelar`, `plan-detalle` (bitácora) |
| Diagnósticos | `diagnosticos` |
| Odontograma completo | `odontograma`, `odontograma-temporal` |
| Selección de piezas | `odontograma-pieza`, `odontograma-superficie` |
| Móvil, tablet y escritorio | Todos los escenarios, por ancho |
| Vacíos | `vacio-atenciones`, `vacio-odontograma`, `vacio-diagnosticos`, `vacio-planes` |
| Errores | `error-atenciones`, `error-odontograma`, `error-diagnosticos`, `error-planes` |
| Abierto desde la línea de tiempo | `linea-registro-abierto` |

## 19. Propuesta para atenciones

Maqueta: `propuesta-atencion-*`.

- Encabezado con fecha, autor y estado. La identidad y las alertas ya están encima.
- Bloque «Para cerrar la atención» visible desde el inicio, con lo que falta.
- Un solo botón dorado: guardar notas. El cierre queda como acción secundaria.
- Hallazgos y diagnósticos en bloques propios, con enlace a su registro.
- Procedimientos con el nombre del plan y del ítem.

## 20. Propuesta para evoluciones

Maqueta: `propuesta-evoluciones-*`.

- La atención cerrada se lee como un documento, sin campos ni bloques plegados.
- Accesos a cada parte, con su cantidad.
- Fecha, hora, autor y estado «Cerrada: solo lectura» arriba; adendas al final, siempre visibles.
- La línea de tiempo abre el plan o la pieza cuando el servidor envía el identificador.

## 21. Propuesta para planes

Maqueta: `propuesta-plan-*`.

- Recuento por estado en lugar de una sola barra.
- Ítems en una columna: pieza, sesiones con procedimiento, último avance y documentos.
- «Realizado» con sesiones pendientes se explica con texto.
- Bitácora con nombre del ítem y enlace a la atención.
- «Diagnósticos relacionados» no aparece: esa relación no existe.

## 22. Propuesta para el odontograma

Maquetas: `propuesta-odontograma-1440` (escritorio), `-1024` y `-768` (tablet), `-375` y `-320` (móvil).

| Medida | Hoy, peor caso | Propuesta |
|---|---|---|
| Número de pieza | 4,8 px | 14 px en todos los anchos |
| Código | 3,3 px | 12 px en todos los anchos |
| Pieza | 17,5 px | 59 a 66 px |
| Piezas ocultas por desplazamiento lateral | Hasta 22 | Ninguna |

- **Escritorio:** arcadas de 16 a todo el ancho; el detalle va debajo.
- **Tablet:** cuatro cuadrantes de 8 piezas.
- **Móvil:** los mismos cuadrantes, en dos filas de 4.
- Decide el ancho disponible, no el de la ventana.
- Lista «Piezas con registro», útil también para teclado y lector de pantalla.
- Se conservan FDI, orden, lateralidad, tramas, códigos y condiciones.

| Alternativa | A favor | En contra |
|---|---|---|
| **Cuadrantes según el ancho (recomendada)** | Todo legible, sin desplazamiento lateral | Separa 11 de 21 y 41 de 31; página más larga |
| Escalado con mínimos | Conserva la arcada | Con mínimos legibles no cabe en tablet ni móvil |
| Desplazamiento contenido | Conserva la arcada y es lo que existe hoy | Oculta piezas |
| Vista ampliada al tocar | Precisión por superficie; ya existe | No resuelve la vista general |
| Selector de arcada | Piezas grandes | Oculta la otra arcada |

**Límites de la maqueta:** las superficies laterales miden unos 18 a 20 px, menos de 44; se mantiene la figura ampliada del panel. No se hizo maqueta de dentición temporal. En la maqueta, el detalle se ve bajo el dibujo en todos los anchos; en móvil y tablet se propone conservar la hoja actual.

**Vista integral:** `propuesta-relaciones-*` es un esquema explicativo, no una pantalla. Distingue relaciones guardadas y ausentes.

## 23. Componentes reutilizables de R0 a R5.3

`sn-notice`, `sn-state`, `sn-status-badge`, `sn-sheet`, `sn-sticky-actions`, `sn-icon`, `sn-pager`, `sn-tabs`, `sn-filter-bar`, `sn-unsaved-changes`, `sn-pdf-frame`, `sn-linked-documents`, `clinical-alerts`, `last-encounters`, `BY_IDENTITY`, `whileOpen` y los tokens `--sn-*`. No hacen falta dependencias ni tokens nuevos.

## 24. Cambios recomendados

| Etapa | Contenido | Depende de |
|---|---|---|
| **R5.4-A. Integridad** | I-01 a I-04 e I-06 a I-10; U-06 | Solo frontend |
| **R5.4-B. Odontograma** | R-01 a R-04 y V-02 | Validación de la distribución |
| **R5.4-C. Atenciones y evoluciones** | U-01, U-05, U-07, U-08, V-01, V-03, V-04, I-11 | Solo frontend |
| **R5.4-D. Planes y línea de tiempo** | U-02 a U-04 | Solo frontend |

Para I-05, sin tocar el servidor, la opción honesta es dejar de pedir el motivo o avisar que no se guarda.

## 25. Requieren validación del odontólogo

1. Lista de 11 condiciones, sus nombres, códigos y tramas.
2. Distribución por cuadrantes en tablet y móvil.
3. Hallazgos de superficie visibles en una pieza marcada como ausente.
4. Si un ítem puede quedar realizado con sesiones pendientes.
5. Si los procedimientos de la lista deberían bastar para cerrar.
6. Si se necesita relacionar diagnóstico y plan.
7. Banda de alertas de R5.3, todavía sin aprobación clínica.

## 26. Requieren backend

Guardar el motivo de cancelación; relaciones diagnóstico–plan, hallazgo–diagnóstico y hallazgo–procedimiento; odontograma por fecha; destino de todas las adendas en la línea de tiempo; valor y etapas del plan. Ninguno está autorizado.

## 27. Riesgos y preguntas pendientes

- I-01 a I-04 deberían corregirse antes de cualquier uso con pacientes reales.
- I-03 e I-04 dependen de una red lenta: son intermitentes y difíciles de notar.
- Proteger más formularios debe reutilizar `sn-unsaved-changes` y nunca retrasar el bloqueo de sesión.
- Mover el detalle del odontograma cambia el flujo actual de escritorio.
- Queda por decidir si se empieza por R5.4-A, que es la recomendación.
