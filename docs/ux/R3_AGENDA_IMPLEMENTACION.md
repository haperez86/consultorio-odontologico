# R3: rediseño de la Agenda

**Fecha:** 23/12/2026. **Estado:** implementado y validado en local, sin commit, pendiente de revisión y aprobación.
**Base:** `docs/ux/C2-DIAGNOSTICO_VISUAL_SONRISA.md`, sobre R0, R1 y R2.

## 1. Resumen

- Cada cita muestra paciente, estado y respuesta del paciente por separado, también en bloques de 30 y 45 minutos.
- Las inasistencias ya no desaparecen. El filtro anterior, «Mostrar canceladas», también las ocultaba sin decirlo.
- «Volver» regresa a la pantalla de origen con su fecha y sus filtros.
- Se corrigió un error anterior: al pasar de una cita a la reprogramada, la pantalla seguía mostrando la anterior, pero las acciones se aplicaban a la nueva.
- No se modificó backend, base de datos, permisos ni reglas de negocio.

## 2. Presentación de las citas

| Vista | Resultado |
|---|---|
| Día, Semana | Media hora mide 48 px (antes 32). El contenido se adapta al tamaño del bloque |
| Mes | Hora, paciente y estado en tres renglones, con icono de respuesta. Dos citas por día y «+N más», como en C2 (antes tres) |
| Lista | Fila compartida con el Panel, en filas continuas por día |
| Resumen de la cita | Estado y respuesta como dos indicadores |

**Qué se ve según el bloque**

| Bloque | Contenido |
|---|---|
| Ancho, desde 600 px | Hora, nombre, servicio, estado y respuesta en columnas |
| Medio, Día en móvil y tableta | Nombre completo; estado y respuesta; hora y servicio |
| Angosto, Semana | «L. Ejemplo», estado y respuesta; hora y servicio si hay altura |
| Menos de 25 minutos | Un renglón con el nombre. Bajo 600 px, estado y respuesta quedan como iconos |

El nombre, el estado y la respuesta completos están siempre en el nombre accesible del bloque y en su resumen.

El dorado ya no marca el día de hoy, la selección ni los títulos de grupo. Queda para la marca, la navegación activa, los enlaces y la acción principal. La línea de la hora actual pasa por detrás de las citas para no tachar su texto. Al abrir el día de hoy, la cuadrícula se sitúa una hora antes de la actual.

## 3. Filtros

| Filtro | Qué hace |
|---|---|
| Estado | Muestra solo ese estado. Al elegir «Cancelada» o «Reprogramada» no hace falta marcar nada más |
| Respuesta del paciente | Paciente rechazó, Sin respuesta, Sin contacto, Esperando respuesta o Paciente confirmó |
| Mostrar canceladas y reprogramadas | Afecta únicamente a esos dos estados |

- Se combinan entre sí. El conteo corresponde a lo que se ve, por ejemplo «2 de 20 citas».
- Si hay canceladas o reprogramadas sin mostrar, el conteo lo indica.
- En Día, Semana y Mes vienen sin mostrar, porque taparían a la cita que ahora ocupa el horario. En Lista vienen visibles. Así funcionaba antes y se conserva.
- «No hay citas» y «Ninguna cita coincide» son mensajes distintos.
- Una solicitud que se cerró por cancelar o mover la cita no se presenta como falta de respuesta.

## 4. Navegación de regreso

- La vista, la fecha, el rango y los filtros quedan en la dirección de la página, sin crear una entrada del historial por cada cambio.
- El enlace de la cita dice «Volver al panel», «Volver a la agenda» o «Volver al paciente».
- El origen se conserva al recargar y con «Atrás» y «Adelante». Si no se conoce, el enlace lleva a la Agenda.
- «Agenda» en el menú vuelve a la vista inicial. «Cancelar» en una cita nueva regresa a la última pantalla de origen.
- No se conserva la posición exacta de desplazamiento dentro de la cuadrícula.

## 5. Archivos

Rutas dentro de `frontend/src/app`, salvo `styles.scss`.

| Archivo | Cambio |
|---|---|
| `features/agenda/agenda-filters.ts` (nuevo) | Reglas de filtro y respuesta del paciente |
| `features/agenda/appointment-origin.service.ts` (nuevo) | Pantalla de origen de una cita |
| `features/agenda/appointment-block.component.ts`, `.scss` (nuevos) | Contenido de los bloques |
| `features/agenda/agenda-filters.spec.ts`, `agenda-navigation.spec.ts` (nuevos) | Pruebas |
| `features/agenda/agenda.page.*` | Filtros, conteo, estado en la dirección, lista y resumen |
| `features/agenda/calendar-grid.component.*`, `calendar-month.component.*` | Tamaños, colores y contenido |
| `features/agenda/appointment-detail.page.ts`, `.html` | Regreso y recarga al cambiar de cita |
| `features/agenda/appointment-form.page.ts`, `.html` | «Cancelar» regresa al origen |
| `features/shell/layout/shell.component.ts` | Registra la pantalla de origen |
| `shared/ui/filter-bar.component.ts`, `styles.scss` | Barra de filtros sin recuadro |

`appointment-card.component.ts` dejó de usarse. No se eliminó.

## 6. Pruebas y build

| Comprobación | Resultado |
|---|---|
| `npx ng test --no-watch` | 68 archivos y 640 pruebas aprobadas (cierre de R2: 623; R1: 602) |
| `npx ng build` | Correcto. Un aviso: `agenda.page.scss` pasa por 46 bytes el tamaño recomendado de 4 kB |

**Pruebas nuevas: 17.** Cinco de reglas de filtro, seis de la página y seis de navegación. Cubren los nueve estados, filtros individuales y combinados, conteos, inasistencias, regreso desde Panel, Agenda y paciente, y cambio de una cita a otra.

**Pruebas existentes ajustadas.** Dos pruebas y un selector de `agenda.page.spec.ts`, solo por el cambio visual aprobado: la Lista usa la fila compartida, Mes muestra dos citas en lugar de tres y «Nueva cita» usa el botón flotante común. Las demás pruebas que ya existían no se modificaron.

## 7. Validación en el navegador

**Capturas:** 90 en `docs/ux/capturas-r3/`, a 320, 375, 768, 1024 y 1440 px. No todos los escenarios tienen los cinco anchos.

| Captura | Escenario |
|---|---|
| `agenda-dia`, `-semana`, `-mes`, `-lista` | Las cuatro vistas. Bajo 768 px no hay vista Semana y se abre Día |
| `agenda-dia-muchos` | Nombres largos, y citas de 15, 20, 25 y 45 minutos |
| `agenda-semana-canceladas`, `-filtros-abiertos`, `-lista-combinado`, `-lista-vacia` | Filtros |
| `agenda-dia-vacio`, `-error` | Sin citas y fallo de consulta |
| `agenda-auxiliar`, `-solo-lectura` | Permisos de recepción y de solo consulta |
| `agenda-resumen`, `cita-desde-agenda`, `cita-desde-panel` | Resumen y detalle |
| `volver`, `volver2` | Recorridos de ida y regreso |
| `reg-panel`, `reg-pacientes`, `reg-form` | Pantallas que comparten las piezas modificadas |

| Tipo | Qué se comprobó |
|---|---|
| Medido en las 90 capturas | Sin desborde horizontal de página, texto de 12 px o más y contraste de 4,5:1 o más |
| Recorrido en Chrome a 375, 768 y 1440 px | Ida y regreso desde Agenda y Panel, «Atrás», «Adelante», recarga y menú |
| Solo revisado a la vista, en una muestra | Jerarquía, uso del color y legibilidad general |

**Límites.** Se usaron respuestas simuladas, datos ficticios y la hora fijada en 13:20. No se probó con teléfono físico, lector de pantalla ni backend real.

## 8. Lo que no se pudo resolver

- Las citas de menos de unos 28 minutos miden menos de 44 px de alto (24 px las de 15 minutos). Agrandarlas falsearía su horario. Se pueden abrir también desde la Lista.
- Un nombre muy largo se recorta con puntos suspensivos en bloques angostos o cortos. Completo está en el resumen y en la Lista.
- Si dos citas comparten horario en Semana, el estado puede recortarse; el icono y el color se mantienen.
- La Semana a 768 y 1024 px se desplaza dentro de su recuadro para no reducir las columnas. La página no se desplaza.

## 9. Pendientes

| Pendiente | Requiere |
|---|---|
| La Agenda no se actualiza sola | Decisión |
| Tira de siete días en móvil, detalle lateral en pantallas anchas, cancelar desde el resumen | Fase siguiente, propuestos en C2 |
| Explicar por qué una cita «Programada» no se puede reprogramar | Fase siguiente |
| Retirar `appointment-card.component.ts` | Autorización |

La renovación de la sesión por el Panel, pendiente al cerrar R3, se corrigió después: sección 5.2 de `docs/ux/R2_PANEL_IMPLEMENTACION.md`.

## 10. Estado de Git

- Rama `feat/documents-professional-link`, HEAD `bfea902`, sin cambios preparados.
- Sin commits, push, merge, PR, despliegues, reinicios ni cambios en la base de datos.
