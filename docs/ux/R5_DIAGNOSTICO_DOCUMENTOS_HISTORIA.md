# R5. Diagnóstico y propuesta: Documentos e Historia clínica

**Estado:** diagnóstico terminado el 2026-12-23, pendiente de aprobación. No se modificó código de la aplicación.
**Método:** aplicación local en Chrome, respuestas simuladas y datos ficticios. No se consultaron historias ni documentos reales, ni se escribió en la base de datos.

## 1. Conclusión

Los dos módulos cubren casi todo lo especificado y respetan los permisos. Los problemas principales son cuatro:

1. **Un PDF abierto en otra pestaña sigue visible después del bloqueo de sesión.** Es un problema de seguridad y conviene resolverlo primero.
2. **Las notas de una atención se pierden sin aviso** al cambiar de sección o salir.
3. **A 1024 px el odontograma es ilegible**: los números de las piezas miden unos 5 px.
4. **La lista y el encabezado del detalle no dicen de qué paciente son los documentos**, y la acción más usada queda al final de una página larga.

## 2. Estado de Git al empezar

Rama `feat/documents-professional-link`, HEAD `bfea902`. 145 archivos modificados, 1201 sin seguimiento y ninguno eliminado, igual que al cerrar R4.3.

## 3. Pantallas recorridas

| Módulo | Estados |
|---|---|
| Documentos del paciente | Lista, vacía, carga y error; nuevo documento, también para un menor sin representante |
| Detalle | Borrador, pendiente de firma, parcialmente firmado, firmado, verificado, rechazado, anulado y expirado; ventanas de firma presencial, anulación y sesión |
| Plantillas | Catálogo, vacío, error, reglas por servicio, detalle y revisión de versión |
| Historia clínica | Sin abrir, resumen, sin registros, paciente inactivo, carga, error general y error de una sección; las nueve secciones, atención en curso y cerrada, y cinco ventanas |
| Roles | Acceso directo por dirección con administrador y auxiliar; plantillas también con odontólogo |

## 4. Qué existe hoy

**Implementado** significa que está en pantalla y tiene servicio en el código. No significa que se haya probado con el servidor real.

### Documentos

| Función | Estado | Observación |
|---|---|---|
| Listado por paciente | Implementado | Sin nombre del paciente, tipo ni firmas pendientes |
| Búsqueda y filtros por paciente | Parcial | Solo hay filtros de asociación dentro de la historia clínica |
| Tipos de documento | Parcial | Se ven en plantillas y al crear, no en la lista del paciente |
| Estados | Implementado | Diez estados con texto, icono y color |
| Ver y descargar PDF | Implementado | Ver D-01 |
| Consentimientos y autorizaciones | Implementado | Con respuestas explícitas y revocación |
| Aprobación profesional | Implementado | Con lista de revisión e historial |
| Firma presencial | Implementado | Paciente, representante, testigo y odontólogo |
| Firma remota | Parcial | Deshabilitada por decisión de F1; la pantalla lo explica |
| Subir plantillas | Implementado | Solo Word, para formatos del consultorio |
| Subir archivos de un paciente | No encontrado | Corresponde a RF-030, prioridad P1 |

### Historia clínica

| Función | Estado | Observación |
|---|---|---|
| Acceso desde la ficha | Implementado | Solo para el odontólogo |
| Alergias, medicamentos y condiciones | Implementado | Siempre visibles en la parte superior |
| Antecedentes (anamnesis) | Implementado | Con versiones |
| Evoluciones y notas por atención | Implementado | Con cierre y adendas |
| Examen y procedimientos realizados | Implementado | Dentro de la atención |
| Odontograma adulto y temporal | Implementado | La lista de condiciones aún espera validación del odontólogo |
| Diagnósticos | Implementado | Con historial |
| Plan de tratamiento | Implementado | Con bitácora y documentos por ítem |
| Ortodoncia | Implementado | Cinco datos con confirmación |
| Consentimientos vinculados | Implementado | Sección Documentos y documentos por ítem |
| Línea de tiempo | Parcial | Es cronológica y se filtra, pero no abre los registros |
| Imágenes y radiografías | No encontrado | RF-030, prioridad P1 |
| Comportamiento con el servidor real | No verificable | Fuera del alcance autorizado |

## 5. Hallazgos

**Defecto** es algo que falla o contradice una regla aprobada. **Mejora** es una recomendación.

### Críticos y altos

| ID | Prioridad | Tipo | Hallazgo | Evidencia |
|---|---|---|---|---|
| D-01 | Crítica | Defecto | El PDF abierto en otra pestaña queda visible después del bloqueo por inactividad | Reproducido desde la sección Documentos de la historia: la aplicación va al ingreso y oculta los datos, pero la pestaña del PDF sigue abierta. El detalle del documento y los comprobantes de Gastos abren archivos del mismo modo; allí se vio solo en el código |
| H-01 | Alta | Defecto | Las notas sin guardar de una atención se pierden sin aviso | Reproducido al cambiar de sección y al volver a la ficha |
| D-02 | Alta | Defecto | Los cambios de un borrador de documento se pierden sin aviso al salir | Reproducido |
| H-02 | Alta | Defecto | A 1024 px el odontograma se comprime | Cada pieza mide 21 × 29 px, su número 4,8 px y los códigos 3,3 px. Un panel casi vacío ocupa la otra mitad |
| D-03 | Alta | Defecto | La lista no nombra al paciente y el detalle tampoco lo hace en el encabezado | `doc-paciente-*`, `doc-firmado-inicio-*` |
| D-04 | Alta | Mejora | En un documento firmado, «Descargar PDF firmado» aparece después de 3,6 pantallas a 375 px y 5,1 a 320 px | La única acción siempre visible es «Anular documento» |
| H-03 | Alta | Defecto | Al recargar o volver de un documento, la historia regresa siempre a Resumen | Reproducido. El enlace que anuncia la pestaña Ortodoncia también abre Resumen |

### Medios y bajos

| ID | Prioridad | Tipo | Hallazgo |
|---|---|---|---|
| D-05 | Media | Mejora | La lista no agrupa ni filtra, y no muestra tipo ni quién falta por firmar. Dos documentos del mismo formato solo se distinguen por fecha y estado |
| D-06 | Media | Mejora | El detalle ya firmado repite la revisión completa y el PDF incrustado antes de las firmas: 4,6 pantallas a 375 px |
| D-07 | Media | Mejora | «Documentos» del menú abre plantillas del consultorio, no documentos de pacientes |
| D-08 | Media | Defecto | «Incluir testigo» tiene la casilla separada de su texto y mal alineada |
| D-09 | Media | Mejora | La sección Documentos de la historia ocupa 7,9 pantallas para ocho documentos a 375 px, con hasta cuatro botones en cada uno |
| D-10 | Baja | Defecto | La revisión de una versión se desborda 6 px a 320 px |
| D-11 | Baja | Defecto | El enlace «Registrarlo en la ficha» mide menos de 44 px de alto |
| H-04 | Media | Mejora | A 375 px las alertas y el selector ocupan cerca de media pantalla en todas las secciones |
| H-05 | Media | Defecto | A 768 y 1024 px las pestañas finales quedan ocultas, sin una señal clara de que se pueden desplazar |
| H-06 | Media | Mejora | El resumen muestra datos administrativos y totales, pero no las últimas atenciones |
| H-07 | Media | Mejora | La línea de tiempo no permite abrir ningún registro |
| H-08 | Media | Defecto | Los textos del odontograma quedan por debajo de 12 px en todos los anchos, salvo el número de pieza en móvil y tableta |
| H-09 | Media | Mejora | La atención en curso muestra tres botones dorados y varios botones de guardado independientes |
| H-10 | Media | Mejora | Atenciones, planes, ítems y ortodoncia repiten tarjetas dentro de tarjetas |
| H-11 | Baja | Mejora | Los registros vigentes usan el color y el icono de advertencia, igual que los problemas reales |

### Qué funciona bien y se conserva

- Alergias, medicamentos y condiciones están visibles en toda la historia.
- Las atenciones cerradas no se editan: se aclaran con adendas que conservan autor y fecha.
- Los estados usan texto, icono y color. El odontograma suma tramas y códigos.
- La firma exige verificación de identidad, lectura y aceptación, sin respuestas marcadas de antemano.
- Sin contar el odontograma, no hay texto menor de 12 px. En las 280 capturas no se detectó contraste inferior a 4,5:1 ni texto cortado.

## 6. Diferencias entre roles

| Acción | Administrador | Odontólogo | Auxiliar |
|---|---|---|---|
| Ver y gestionar documentos de pacientes | No | Sí | No |
| Ver y escribir la historia clínica | No | Sí | No |
| Gestionar plantillas y reglas | Sí | Sí | No |
| Aprobar versiones de plantilla | No | Sí | No |

Con la dirección directa de la historia, administrador y auxiliar ven «Sin acceso». Lo mismo ocurre con los documentos de un paciente para el administrador y con las plantillas para el auxiliar. El resto de la tabla sale de los permisos definidos en el código y las migraciones.

No se probó con cuentas reales. No se propone cambiar permisos ni crear asignaciones entre profesionales.

## 7. Responsive

| Ancho | Documentos | Historia clínica |
|---|---|---|
| 320 y 375 | Tarjetas legibles; detalle muy largo | Alertas altas; odontograma con desplazamiento lateral controlado |
| 768 | Correcto | Pestañas ocultas; odontograma legible con desplazamiento |
| 1024 | Correcto; detalle firmado de 4 pantallas | Pestañas ocultas; **odontograma ilegible** |
| 1440 | Correcto; detalle firmado de 3,4 pantallas | Odontograma completo, con números de 10,7 px |

La superficie superior de una pieza mide 45 × 14 px en móvil. El panel de la pieza ofrece superficies más grandes, por lo que esa es la vía que se debe reforzar.

## 8. Propuesta

Mantiene el sistema de R0 a R4: navegación negra, superficies blancas, filas continuas, Inter y dorado para marca, navegación activa y acción principal. No agrega dependencias.

### Documentos

- **Encabezado:** título, paciente, final del documento de identidad y edad.
- **Lista en tres grupos:** Por completar, Firmados y Sin vigencia. Es solo una forma de ordenar los estados actuales.
- **Fila:** formato, tipo, fecha pertinente, estado, quién falta por firmar y acción.
- **Filtros locales por estado y tipo.** No necesitan cambios en el servidor. El tipo se obtiene cruzando la lista con el catálogo de plantillas, que ya existe.
- **Detalle según el estado:** el borrador empieza por los datos; el pendiente, por la revisión y las firmas; el firmado, por descargar y ver.
- **Respaldo plegado:** revisión, datos, integridad, sesiones e historial siguen disponibles, con su resultado a la vista. Un fallo de integridad se muestra siempre abierto.
- **Anular** pasa al final, separado de las acciones habituales.

### Historia clínica

- **Encabezado:** se conserva el documento completo, porque aquí ayuda a confirmar la identidad.
- **Alertas compactas:** mismo contenido, agrupado en renglones. Nada se oculta ni se resume.
- **Resumen:** las últimas atenciones primero y los datos administrativos después. Usa el listado de atenciones existente.
- **Secciones:** a 768 y 1024 px las pestañas pasan a dos filas, todas visibles.
- **Sección en la dirección:** por ejemplo, `?seccion=plan`. Contiene solo el nombre de la sección, sin datos del paciente.
- **Atenciones, planes y diagnósticos:** filas continuas con fecha, motivo, autor y estado.
- **Odontograma:** ancho completo hasta que haya espacio real para el panel. Números de al menos 12 px y panel de pieza como vía principal en pantallas táctiles.
- **Línea de tiempo:** cada registro abre su sección o atención cuando el servidor entrega la referencia.

### Maquetas

`propuesta-documentos-*`, `propuesta-documento-*` y `propuesta-historia-*`, a 375, 768 y 1440 px, en `docs/ux/capturas-r5/`. No hay maqueta del odontograma: sus medidas se validarían durante la implementación.

## 9. Qué es visual y qué cambia funcionalidad

| Tipo | Contenido |
|---|---|
| Visual | Encabezados, orden, grupos, filas, alertas compactas, pestañas, tamaños del odontograma y casilla del testigo |
| Comportamiento de pantalla, sin servidor | Cierre del PDF al bloquear, avisos de cambios sin guardar, sección en la dirección, filtros locales y enlaces de la línea de tiempo |
| Funcionalidad clínica, **no incluida** | Imágenes y radiografías, archivos del paciente, firma remota, nuevos campos, cambios en condiciones, estados, cierres, adendas o aprobación |

## 10. Etapas sugeridas

| Etapa | Contenido | Hallazgos |
|---|---|---|
| R5.1 Protección | PDF y bloqueo de sesión; aviso de notas y borradores sin guardar | D-01, D-02, H-01 |
| R5.2 Documentos | Lista, nuevo documento, detalle y ajustes de plantillas | D-03 a D-08, D-10, D-11 |
| R5.3 Historia: estructura | Encabezado, alertas, secciones, resumen y línea de tiempo | H-03 a H-07 |
| R5.4 Historia: registros | Atenciones, diagnósticos, planes, ortodoncia, documentos vinculados y odontograma | H-02, H-08 a H-11, D-09 |

En R5.1, el aviso reutilizaría el mecanismo de R4.2. El bloqueo de sesión conserva la prioridad: no espera ni pregunta. Para el PDF se recomienda mostrarlo dentro de la aplicación, de modo que el bloqueo existente lo retire. Los comprobantes de Gastos tienen el mismo patrón y necesitarían autorización aparte por estar en Finanzas.

H-02 podría adelantarse a R5.1 si el consultorio usa pantallas de unos 1024 px.

## 11. Capturas

280 imágenes de la aplicación (56 estados en cinco anchos) y 9 maquetas en `docs/ux/capturas-r5/`. El nombre indica escenario y ancho.

| Ancho del nombre | Resolución base |
|---|---|
| 320 | 320 × 568 |
| 375 | 375 × 812 |
| 768 | 768 × 1024 |
| 1024 | 1024 × 768 |
| 1440 | 1440 × 900 |

Las pantallas largas se capturaron con la altura completa.

| Para ver | Abrir |
|---|---|
| Lista de documentos y sus estados | `doc-paciente-*` |
| Crear un documento | `doc-nuevo-*`, `doc-nuevo-menor-*` |
| Detalle por estado | `doc-borrador-*`, `doc-por-revisar-*`, `doc-parcial-*`, `doc-firmado-*`, `doc-verificado-*`, `doc-rechazado-*`, `doc-anulado-*`, `doc-expirado-*` |
| Plantillas | `doc-catalogo-*`, `doc-reglas-*`, `doc-plantilla-*`, `doc-version-*` |
| Ventanas | `doc-ventana-*`, `hc-ventana-*`, `hc-odontograma-pieza-*` |
| Historia, vacíos y errores | `hc-inicio-*`, `hc-resumen-*`, `hc-sin-*`, `hc-anamnesis-vacia-*`, `hc-cargando-*`, `hc-error-*`, `hc-seccion-error-*`, `hc-inactivo-*` |
| Secciones | `hc-anamnesis-*`, `hc-atenciones-*`, `hc-atencion-*`, `hc-odontograma-*`, `hc-diagnosticos-*`, `hc-planes-*`, `hc-plan-detalle-*`, `hc-ortodoncia-*`, `hc-documentos-*`, `hc-linea-*` |
| Roles | `rol-*` |

## 12. Limitaciones

- Las respuestas fueron simuladas. No se probaron el servidor, la base de datos, PDF reales ni cuentas reales.
- Las acciones que escriben se abrieron, pero no se completaron.
- El bloqueo se provocó con la señal de cierre que comparten las pestañas, no esperando el tiempo de inactividad.
- No se capturaron la aprobación con datos de ortodoncia, un documento con integridad alterada ni la página pública de firma remota.
- La prioridad del cambio en 1024 px depende de los equipos del consultorio, que no se conocen.
- No hubo teléfonos o tabletas físicas, Safari ni lector de pantalla.
- El contraste y los tamaños se midieron de forma automática. No equivalen a una auditoría completa de accesibilidad.

## 13. Riesgos

- La aprobación, la emisión y la firma comparten la pantalla de detalle. Reordenarla exige conservar todas sus pruebas y condiciones.
- Compactar alertas no debe reducir su visibilidad. Conviene que el odontólogo valide la maqueta.
- La lista de condiciones del odontograma sigue pendiente de validación profesional.
- Por lectura del código, la emisión de documentos no parece comprobar si el paciente está inactivo. No se probó y requiere una decisión funcional.
