# R4.1. Lista de pacientes: implementación

**Fecha:** 23/12/2026. **Estado:** implementada en local, con el ajuste final de contexto y privacidad (sección 12), pendiente de revisión. R4.2 y R4.3 no se iniciaron.

## 1. Resumen

- La búsqueda es el control principal y tiene un botón propio para limpiarla.
- Los pacientes se muestran en filas continuas en todos los anchos. Toda la fila abre la ficha y el teléfono permite llamar.
- Solo llevan insignia los pacientes inactivos y los menores sin representante.
- Al volver de una ficha abierta desde la lista se recuperan la búsqueda, el filtro, la página y la posición.
- La dirección es siempre `/pacientes`: nunca contiene lo que se busca.

| Problema de R4 | Resultado |
|---|---|
| P-01 Se pierde el contexto al volver | Resuelto con el enlace, Atrás y Adelante. Una recarga empieza de cero, por privacidad |
| P-09 Faltan teléfono y edad a 768 px | Resuelto |
| P-10 La lista desaparece mientras se busca | Resuelto: quedan los resultados anteriores, atenuados |
| P-15 «Activo» en todas las filas | Resuelto |
| P-18 Textos de la lista | Resuelto. El doble punto de la ficha queda para R4.3 |

Durante el trabajo también se corrigieron dos consultas innecesarias: al escribir solo espacios y al cambiar el filtro mientras se escribía.

## 2. Diferencias frente al diagnóstico

- El diagnóstico recomendaba llevar estado y página en la dirección. Se guardan en memoria junto con la búsqueda, para que nunca queden separados.
- La fecha de nacimiento completa ya no está en la lista; queda la edad. Así lo muestra la maqueta aprobada.
- Se agregó «Estado: Inactivos ✕» cuando hay un filtro aplicado. La maqueta no lo mostraba; esta tarea pide un indicador y una forma de quitarlo.
- En móvil, documento y edad se separan con espacio y no con un punto. A 320 px la edad baja de línea para no chocar con el teléfono.
- La lista no ofrece editar ni desactivar. No existían allí y no se agregaron.

## 3. Componentes reutilizados

- **R0:** tokens, botones, campos, tipografía y tonos.
- **R1:** `sn-filter-bar`, `sn-pager`, `sn-state`, `sn-status-badge`, `sn-icon` y `sn-sheet`.
- **R3:** la idea de `AppointmentOrigin`, que anota el origen en la entrada del historial.
- **Seguridad:** `SessionLock` y `SessionService`, sin cambios.

## 4. Archivos

| Archivo | Cambio |
|---|---|
| `features/patients/patient-list.page.ts` y `.html` | Modificados. Ya tenían cambios de fases anteriores, que se conservan salvo la tabla y las tarjetas, reemplazadas por filas |
| `features/patients/patient-list.page.spec.ts` | Modificado |
| `features/patients/patient-list.page.scss` | Nuevo |
| `features/patients/patient-list-context.service.ts` y `.spec.ts` | Nuevos |
| `shared/ui/filter-bar.component.ts` | Opción nueva `wrap`, desactivada por defecto. Las demás pantallas no cambian |

## 5. Persistencia de búsqueda y filtros

La búsqueda, el estado, la página y la posición viven solo en la memoria de la página abierta. Se recuperan únicamente en el recorrido lista → ficha → lista. Las reglas completas están en la sección 12.

## 6. Protección de datos en la URL

- La dirección de la lista se comprobó en las 67 capturas, en Chrome y en las pruebas: siempre fue `/pacientes`, sin parámetros.
- El historial del navegador guarda solo la clave.
- Tras cerrar la sesión, Atrás y la recarga llevan al inicio de sesión, sin texto ni datos guardados.

La petición interna al servidor sigue siendo `GET /api/patients?q=…`. Es el contrato existente. No aparece en la barra ni en el historial, pero un proxy o servidor configurado para registrar peticiones sí podría guardarla. Cambiarlo requiere modificar el backend.

## 7. Adaptación responsive

| Ancho | Presentación | Filas completas a la vista, antes y ahora |
|---|---|---|
| 320 | Filas de hasta tres líneas; filtro en ventana | 1 → 3 |
| 375 | Filas de dos líneas; filtro en ventana | 3 → 8 |
| 768 | Documento bajo el nombre; edad y teléfono en columnas | 14 → 13 |
| 1024 | Cuatro columnas | 7 → 9 |
| 1440 | Cuatro columnas | 11 → 11 |

A 375 px, 20 pacientes pasan de 4053 a 1727 px de alto.

## 8. Pruebas y resultados

### Pruebas automáticas

- **Suite completa:** 712 de 712 en 71 archivos. Antes de R4.1 eran 691.
- **Build:** correcto. Continúa un aviso anterior: `agenda.page.scss` supera por 46 bytes el tamaño recomendado.
- **Nuevas:** 26 pruebas de la lista y su contexto, que reemplazan a las 5 anteriores. Cubren los 17 puntos pedidos. El cambio de tamaño real se comprobó en Chrome.

Las 5 anteriores se reescribieron porque buscaban la tabla y las tarjetas, que ya no existen. Los comportamientos que verificaban siguen cubiertos. No se tocaron pruebas de otros módulos.

### Medición automática en las 67 capturas

- Sin desbordamiento horizontal ni texto cortado.
- Contraste mínimo de 4,5:1 y texto mínimo de 12 px.
- Teléfono, botones y filas de al menos 44 px de alto. El enlace del nombre mide 23 px, pero su zona táctil es toda la fila.

### Recorrido en Chrome con respuestas simuladas

Limpiar y paginar, correctos. Los recorridos de navegación y sesión se repitieron tras el ajuste final (sección 12).

### Inspección visual

Se comparó con las maquetas aprobadas. Coincide, salvo lo indicado en la sección 2.

### Defectos propios encontrados y corregidos

- A 320 px la edad se encimaba con el teléfono.
- El contexto se consultaba demasiado tarde y no se recuperaba con el enlace.
- La posición se guardaba cuando las filas ya no estaban.

## 9. Capturas

67 imágenes en `docs/ux/capturas-r4-1/`, con nombre `escenario-ancho.webp`: lista inicial y completa, búsqueda, filtro, filtro con búsqueda, sin coincidencias, sin pacientes, error, carga, página 2 y los tres roles, en los cinco anchos; y la ventana de filtros en 320 y 375. Todos los datos son ficticios.

## 10. Limitaciones

- Las respuestas fueron simuladas. No se probó con el backend real ni con cuentas reales de cada rol.
- No se probó en teléfonos físicos, Safari ni con lector de pantalla.
- Al saltar varias entradas de una vez entre dos visitas a la lista, la pantalla no cambia. Desde ahí se conserva lo que se está viendo.

## 11. Pendientes

**R4.2, formularios:** errores visibles, aviso de datos sin guardar, formatos, nombre al editar, duplicados y confirmación (P-02 a P-06 y P-11).

**R4.3, ficha:** orden, citas, avisos con acción, teléfono y ventanas (P-07, P-08, P-12 a P-14, P-16, P-17, P-19, P-20 y el doble punto de P-18).

## 12. Ajuste final: contexto y privacidad

### Problema encontrado

El servicio guardaba «la última lista vista» y la recuperaba al volver desde cualquier dirección que empezara por `/pacientes/`. No sabía quién había abierto la ficha. Por eso, una ficha abierta desde el Panel devolvía una búsqueda anterior.

Además, para sobrevivir a una recarga, el texto buscado pasaba un momento por `sessionStorage`.

### Origen de navegación

- Cada visita a la lista recibe una clave sin significado, creada por la propia lista.
- Las pantallas del paciente abiertas desde esa visita llevan la misma clave en su entrada del historial.
- Una ficha abierta desde el Panel, la Agenda o una dirección directa no lleva clave.

### Reglas de restauración

| Situación | Resultado |
|---|---|
| Lista → ficha → lista, con el enlace, Atrás o Adelante | Recupera la búsqueda que abrió esa ficha |
| Lista → ficha → historia, documentos o cuenta → ficha → lista | Igual: sigue siendo el mismo recorrido |
| Lista → nuevo paciente → lista | Igual: el formulario pertenece a Pacientes |
| Panel, Agenda u otro módulo → ficha → lista | Lista limpia |
| Lista → ficha → otro módulo → ficha → lista | Lista limpia |
| Lista → otro módulo → Atrás | Lista limpia |
| Acceso directo, recarga, pestaña nueva o duplicada | Lista limpia |

Si hay varias búsquedas en el historial, cada ficha vuelve a la suya y no a la más reciente.

### Ciclo de vida

1. **Se crea** al abrir la lista.
2. **Se actualiza** al buscar, filtrar, paginar o salir de la pantalla.
3. **Se consume** al volver: la visita nueva recibe una copia y pasa a ser el origen vigente.
4. **Se elimina** al entrar en otro módulo o terminar la sesión: cierre manual, cinco minutos sin uso, `401` o bloqueo desde otra pestaña.

El fin de sesión lo sigue decidiendo `SessionLock`; el servicio solo escucha su aviso. También comprueba que el usuario sea el mismo antes de restaurar.

### Privacidad

- El texto buscado está solo en memoria. No se escribe en la dirección, el historial, `localStorage`, `sessionStorage`, IndexedDB, cookies ni `window.name`.
- El historial recibe únicamente la clave, que no sirve fuera de la página que la creó.
- Se retiró todo el mecanismo de recarga y su arranque en `app.config.ts`, que vuelve a ser idéntico al del repositorio.

### Comportamiento tras recargar

Al recargar la lista o la ficha, la lista empieza limpia. Es la prioridad acordada: privacidad antes que recuperar el estado.

### Pruebas realizadas

- **Automáticas:** 13 pruebas del contexto, con la ficha real, su enlace «Volver a pacientes» y el historial real. Reemplazan a las 6 anteriores. Se retiraron las que exigían recuperar tras recargar, porque ese comportamiento ya no se permite.
- **Sensibilidad:** se rompió la lógica a propósito en cuatro puntos. Un punto no lo detectaba ninguna prueba; se agregó la comprobación y ahora se detectan los cuatro.
- **Chrome, con respuestas simuladas:** casos A a E correctos, con los cuatro cierres y un nuevo ingreso después de cada uno. Los cinco minutos se simularon adelantando el reloj y el bloqueo desde otra pestaña, enviando su aviso.
- **Suite y build:** 712 de 712 y build correcto.

### Limitaciones abiertas

- La petición interna sigue siendo `GET /api/patients?q=…`, según el contrato del backend.
- Si desde la ficha se va a una cita o a una orden de finanzas y se regresa, la búsqueda ya no se recupera.
- Falta validar con el backend real y en teléfonos físicos.
