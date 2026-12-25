# R5.3. Diagnóstico y propuesta: estructura de la Historia clínica

Fecha: 23/12/2026. Solo diagnóstico: no cambió código, backend ni base de datos. Pendiente de aprobación.

## 1. Conclusión

La historia cubre las funciones previstas, pero tiene un defecto crítico que R5 no detectó: **puede mostrar el nombre y las alertas de un paciente mientras lee y guarda en la historia de otro**. Conviene corregirlo antes que el diseño, porque también afecta a otras tres pantallas.

El resto de R5.3 consiste en conservar el lugar de trabajo, compactar las alertas sin ocultar nada, mostrar todas las secciones y convertir el resumen y la línea de tiempo en puntos de acceso. Todo se puede hacer sin backend, salvo lo indicado en la sección 7.

## 2. Alcance

Incluye encabezado, alertas, navegación entre secciones, resumen y línea de tiempo (H-03 a H-07 de R5).

No incluye el contenido de atenciones, diagnósticos, planes, ortodoncia, odontograma ni documentos vinculados, que corresponde a R5.4. Tampoco imágenes ni radiografías (RF-030).

Requisitos relacionados: RF-019, RF-021, RF-022, RF-029 y CA-07 de la especificación v1.0.

## 3. Hallazgos

«Reproducido» significa comprobado en Chrome con respuestas simuladas y datos ficticios.

### Críticos y altos

| ID | Severidad | Hallazgo | Evidencia |
|---|---|---|---|
| H-12 | **Crítica** | Al volver con el historial del navegador de la historia de un paciente a la de otro, siguen el nombre, el documento y las alertas anteriores. Las secciones leen y escriben en la historia de la dirección | Reproducido. Con la dirección de un paciente con alergias, la pantalla mostró a otro «sin alergias» y envió la nueva alergia al primero. Captura `actual-paciente-anterior-1440` |
| H-13 | Alta | Si se guarda una alergia y falla la actualización posterior, la banda conserva los datos viejos sin avisar | Reproducido. La banda no mostró la alergia guardada ni ningún mensaje |
| H-03 | Alta | Recargar, volver de un documento o usar Atrás hace perder la sección y la atención abierta | Reproducido. Atrás desde una atención sale de la historia y lleva a la ficha |

H-12 ocurre al saltar varias páginas de una vez, por ejemplo manteniendo presionado el botón Atrás. No ocurre al entrar por la ficha.

La misma causa está en otras pantallas:

| Pantalla | Resultado | Consecuencia |
|---|---|---|
| Editar paciente | Reproducido: conserva los datos del anterior | Por lectura del código, guardar enviaría esos datos a la ficha del otro paciente. No se ejecutó el guardado |
| Nuevo documento | Reproducido: conserva el nombre anterior | Por lectura del código, el borrador se crearía para el otro paciente |
| Cuenta del paciente | Reproducido: conserva nombre y saldos | Información financiera de otro paciente en pantalla |
| Detalle de orden y de laboratorio | Mismo patrón en el código, no probado | Por confirmar |
| Ficha, lista y detalle de documentos | Correctas en la ficha y la lista. El detalle tiene pruebas de R5.2 | Sin cambios |

R5.2 corrigió la lista y el detalle de documentos, pero no «Nuevo documento».

### Medios y bajos

| ID | Severidad | Hallazgo | Evidencia |
|---|---|---|---|
| H-14 | Media | En la línea de tiempo, una respuesta tardía reemplaza a la vigente | Reproducido. Sin filtros marcados quedaron 2 de 12 registros, sin indicarlo |
| H-15 | Media | La banda muestra la sustancia, pero no la reacción registrada | El servidor ya la entrega |
| H-16 | Media | «Sin alergias registradas» se ve igual cuando la anamnesis nunca se hizo | El resumen ya informa si existe anamnesis |
| H-04 | Media | Las alertas ocupan mucho espacio en móvil | 260 px; con 15 registros, 832 px en una pantalla de 568 |
| H-05 | Media | Hay secciones ocultas sin una señal clara | 4 a 768 px (Plan, Ortodoncia, Documentos y Línea de tiempo) y 3 a 1024 px |
| H-06 | Media | El resumen no muestra las últimas atenciones. «Ir a la atención» lleva a la lista, no a la atención | Reproducido |
| H-07 | Media | La línea de tiempo no abre registros. En móvil, los filtros ocupan entre 278 y 374 px antes del primero | Medido |
| H-17 | Baja | Con las flechas del teclado se carga cada sección por la que se pasa | Reproducido. Las que consultan datos auditados dejan registros de lectura no buscada |

### Qué se conserva

- La historia nombra al paciente con el documento completo.
- Alertas visibles en todas las secciones.
- Aviso de cambios sin guardar y prioridad del bloqueo de sesión.
- Paciente inactivo en solo lectura y sección Documentos según permisos.
- Sin desbordes ni contraste insuficiente en las 40 combinaciones medidas.

## 4. Propuesta

**Primero, H-12.** Una regla general de navegación: si cambia el paciente u otro identificador de la dirección, la pantalla se crea de nuevo. Es un cambio pequeño en `app.config.ts` que cubre todas las pantallas afectadas, incluidas las de Finanzas. La alternativa es corregir cada pantalla por separado: toca más archivos y deja expuestas las futuras.

**Alertas**
- Un renglón por grupo, con cantidad y todos los elementos. Nada se oculta ni se pliega.
- Reacción de la alergia entre paréntesis.
- Si no hay anamnesis, la banda lo dice.
- Si falla la actualización, avisa que las alertas pueden estar desactualizadas y ofrece «Reintentar».

**Secciones**
- A 768 y 1024 px, dos filas con todas visibles. En móvil sigue el selector.
- Con teclado, las flechas mueven el foco y Entrar abre la sección. Reportes de Finanzas usa el mismo componente y conserva su comportamiento.

**Dirección**
- `?seccion=atenciones&atencion=<identificador>`. Sin nombres, documentos, teléfonos, filtros ni texto clínico. El identificador es interno, como el del paciente y los documentos en las direcciones actuales.
- Atrás recorre las secciones. Recargar y volver de un documento conservan el lugar.
- Un valor desconocido o sin permiso abre Resumen.
- El aviso de cambios sin guardar debe seguir actuando también con Atrás.

**Resumen**
- Últimas tres atenciones, con «Continuar atención» si corresponde. Usa el listado existente.
- Los totales enlazan a su sección. Los datos administrativos y la asignación del número van después.

**Línea de tiempo**
- Agrupada por día, con cantidad total y filtros plegados.
- Cada registro abre lo que el servidor permite identificar:

| Registro | Destino |
|---|---|
| Atención o adenda de una atención | Esa atención |
| Anamnesis, alergia o medicamento | Sección Anamnesis |
| Diagnóstico, hallazgo, plan o avance | Su sección, no el registro exacto |
| Adenda de anamnesis, diagnóstico o plan | Sin enlace |

## 5. Medidas de la propuesta

| Ancho | Alertas hoy | Propuesta | Con 15 registros hoy | Propuesta |
|---|---|---|---|---|
| 320 | 260 px | 180 px | 832 px | 507 px |
| 375 | 260 px | 159 px | 752 px | 398 px |
| 768 | 201 px | 115 px | 549 px | 246 px |
| 1024 | 201 px | 93 px | 453 px | 224 px |
| 1440 | 149 px | 93 px | 389 px | 137 px |

La propuesta incluye la reacción. Son medidas de maqueta y se repetirán sobre la implementación.

## 6. Orden sugerido

| Paso | Contenido | Hallazgos |
|---|---|---|
| 1 | Datos del paciente correcto en todas las pantallas afectadas | H-12 |
| 2 | Sección y atención en la dirección, con el aviso de cambios | H-03 |
| 3 | Alertas y secciones | H-04, H-05, H-13, H-15 a H-17 |
| 4 | Resumen y línea de tiempo | H-06, H-07, H-14 |

Cada paso empieza con una prueba que reproduce el defecto. Al final: suite completa, build y capturas en cinco anchos.

## 7. Limitaciones que requieren backend

- La línea de tiempo no indica a qué registro pertenece una adenda que no es de una atención, ni a qué plan pertenece un avance.
- Los títulos son genéricos por diseño: «Evolución cerrada» no incluye el motivo.
- Los documentos no aparecen en la línea de tiempo.

No se propone resolverlas en R5.3.

## 8. Riesgos

- **Aviso de cambios sin guardar:** con la configuración actual, el enrutador no lo consulta si solo cambian los parámetros de la dirección. Se debe configurar y probar con Atrás y Adelante.
- **Alertas:** el odontólogo debería validar la maqueta y la inclusión de la reacción antes de usarla con pacientes.
- **Regla de navegación:** alcanza a todas las pantallas con identificador. Requiere la suite completa.
- **Auditoría:** abrir una atención desde la línea de tiempo queda registrado como lectura, igual que hoy desde la lista.

## 9. Capturas

56 imágenes en `docs/ux/capturas-r5-3-diagnostico/`:

- 40 del estado actual: ocho estados en cinco anchos.
- 1 del defecto H-12.
- 15 maquetas (`propuesta-resumen`, `propuesta-alertas` y `propuesta-linea`) en cinco anchos.

Resoluciones: 320 × 568, 375 × 812, 768 × 1024, 1024 × 768 y 1440 × 900. Las capturas de página completa son más altas.

## 10. No verificado

- Servidor, base de datos y cuentas reales.
- Teléfonos y tabletas físicos, Safari y lector de pantalla.
- El guardado en «Editar paciente» y «Nuevo documento» con el paciente cambiado.
