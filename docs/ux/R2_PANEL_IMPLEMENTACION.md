# R2: rediseño del Panel

**Fecha:** 23/12/2026. **Estado:** cerrado en local con dos ajustes (sección 5.1) y una corrección de seguridad (sección 5.2), sin commit.
**Base:** sección 8 de `docs/ux/C2-DIAGNOSTICO_VISUAL_SONRISA.md`, sobre R0 y R1.

## 1. Resumen ejecutivo

- El Panel responde ahora quién sigue, qué hay que resolver y cómo va el día.
- «Por resolver» reúne los rechazos, las solicitudes vencidas, los pacientes sin contacto y las que esperan respuesta. Indica su alcance: «Próximos 7 días».
- El estado de la cita y la respuesta del paciente son siempre dos indicadores separados. Un rechazo no cambia la cita.
- No se modificó backend, base de datos, permisos, reglas de negocio ni otros módulos.

## 2. Archivos modificados

| Archivo | Cambio |
|---|---|
| `features/dashboard/dashboard.page.ts`, `.html`, `.scss` | Nueva composición y comportamiento |
| `features/dashboard/dashboard-view.ts` (nuevo) | Prepara filas, próxima cita y casos por resolver |
| `features/dashboard/dashboard.page.spec.ts` | 31 pruebas nuevas y una ajustada (sección 7) |
| `shared/ui/appointment-row.component.ts` | El enlace admite `null`, para quien no puede abrir citas |
| `styles.scss` | `.sn-fab`, botón flotante común; hoy solo lo usa el Panel |

## 3. Nueva distribución del Panel

| Bloque | Contenido |
|---|---|
| Encabezado | Fecha como título, resumen de la jornada, «Buscar paciente» y «Nueva cita» |
| Resumen | Citas de hoy, en recepción, en atención y completadas, en una línea |
| Próxima cita | Hora, paciente, servicio, duración, estado, respuesta y acción permitida |
| Citas de hoy | Fila compartida de R1, en orden horario, con marca de la hora actual. Las finalizadas y canceladas se pliegan, con su desglose visible |
| Por resolver | Cuatro grupos, del más urgente al menos. Hasta tres casos por grupo y «Ver los n» |
| Avisos administrativos | Recordatorios bloqueados y menores sin representante, al final |

**Orden por ancho.** Hasta 1023 px hay una columna: resumen, próxima cita, por resolver, citas de hoy y avisos. Desde 1024 px, las citas de hoy van a la izquierda y «Por resolver» a la derecha, en proporción 1,7 a 1.

**Decisiones de diseño**
- El dorado queda para «Nueva cita». La acción de la próxima cita es negra, para no competir.
- «Esperando respuesta» muestra solo la cantidad hasta que se despliega, como en C2: todavía no requiere intervención.
- El botón flotante móvil lleva solo el icono, con nombre accesible, para tapar lo menos posible. La página deja espacio libre al final.
- Se retiraron el saludo, las tarjetas de totales, «Por confirmar» y el acceso «Nuevo paciente», que no están en C2. Ese acceso sigue en Pacientes.

## 4. Fuentes de datos utilizadas

| Fuente | Permiso | Qué aporta |
|---|---|---|
| `GET /api/dashboard` | `dashboard:read` | Fecha, zona horaria, totales, citas de hoy, próxima cita y avisos |
| `GET /api/appointments` | `appointment:read` | Una consulta de hoy y los seis días siguientes: respuestas, motivo de no contacto y paciente |
| `POST /api/appointments/{id}/transition` | `appointment:write` o `appointment:attend` | Acción de la próxima cita. Es la misma que ya usa el detalle |

- Sin `appointment:read` no se hace la segunda consulta, «Por resolver» no aparece y no se ofrecen enlaces a citas.
- Si falla la segunda consulta, la jornada sigue visible y el bloque permite reintentar.
- La duración se calcula con las horas de inicio y fin.
- `/api/dashboard` puede devolver como próxima una cita que ya está en atención. En ese caso el Panel muestra la siguiente que no ha empezado.
- «Por resolver» incluye citas programadas, pendientes de confirmación y confirmadas que aún no terminan.

## 5. Interacciones implementadas

| Elemento | Destino o efecto |
|---|---|
| Fila de cita y cada caso | Detalle de esa cita. En un rechazo, el enlace dice «Resolver» |
| Sin contacto | Cita y ficha del paciente, según permisos |
| Acción de la próxima cita | Siguiente paso permitido, por ejemplo «Registrar llegada»; luego se actualiza el Panel |
| Próxima cita rechazada | No ofrece confirmarla: lleva al detalle para decidir |
| «Ver agenda», «Ver la semana» | Agenda en ese día o en esa semana |
| «Nueva cita», «Buscar paciente» | Flujos existentes |

Lo desplegado se guarda en la dirección (`?ver=`). Al volver con «Atrás» desde una cita se conserva; se comprobó en el navegador a 375 y 1440 px.

### 5.1 Ajustes de cierre

**A. Cita confirmada por el personal.** Sale de «Por resolver» aunque el paciente no haya contestado o no se le haya podido avisar. No se modifica la respuesta del paciente ni se le registra como confirmado, y la cita sigue en las listas del día. Un rechazo sí permanece, aunque el personal haya confirmado: alguien debe decidir qué hacer con la cita.

**B. Actualización automática.**
- Se consulta cada 60 segundos mientras el Panel está visible y hay interacción (ver sección 5.2).
- Con la pestaña oculta no se consulta. Tampoco si hay otra consulta en curso o se está registrando una acción.
- Solo usa las dos consultas de lectura que ya existían. No escribe nada.
- Conserva lo desplegado, el foco y la posición. Al salir del Panel se cancelan el temporizador y las consultas.
- Se muestra «Actualizado a las HH:mm». Si una actualización falla, los datos quedan en pantalla con el aviso «No se pudo actualizar. Datos de las HH:mm.».

### 5.2 Corrección de seguridad: la sesión en pantallas desatendidas

**Riesgo.** Con el Panel visible y nadie delante, la sesión no se cerraba nunca.

**Causa comprobada.** El servidor cierra la sesión tras 30 minutos sin consultas (`spring.session.timeout=30m`). Se ensayaron Spring Session 4.2.0 y Spring Security 7.2.0, las versiones del proyecto, con una sesión en memoria y una configuración reducida equivalente:

| Consulta | Efecto sobre una sesión con 20 minutos sin uso |
|---|---|
| `GET /api/dashboard` | La inactividad vuelve a cero |
| `GET /api/appointments` | La inactividad vuelve a cero |
| `GET /api/public/branding` | Ninguno |

Una consulta por minuto mantuvo la sesión abierta durante la hora ensayada. Una sesión vencida respondió 401 y no se recuperó ni se creó otra.

En el resto de la aplicación no hay consultas periódicas. El temporizador de la Agenda solo mueve la marca de la hora. No existía ninguna protección de inactividad en el navegador ni renovación de sesión en el interceptor.

**Solución.** Está solo en `dashboard.page.ts`, el único lugar que consulta por su cuenta. No se modificó el backend.

| Situación | Comportamiento |
|---|---|
| Interacción | Cuentan clic, toque, rueda del ratón y teclado |
| No es interacción | Mover el ratón, enfocar la ventana, volver a la pestaña, las consultas, una tecla atascada, y Ctrl, Alt, Mayús o Windows por sí solas |
| 5 minutos sin interacción | Se detiene el temporizador y se cancela la consulta en curso, sin encadenar la segunda |
| Primera interacción tras la pausa | Una sola actualización; después se reanuda el ciclo de 60 segundos. Se conserva lo desplegado |
| Pestaña oculta | Se detiene el ciclo. Al volver no se consulta hasta que haya una interacción |
| Salir del Panel | Se retiran temporizadores y avisos, y se cancelan las consultas |
| Equipo suspendido | Al despertar no se consulta |
| Respuesta 401 | Actúa el interceptor existente: borra la sesión local y lleva a `/login`. No hay reintentos |

**Efecto.** La última consulta automática ocurre antes de los 5 minutos. Sin nadie delante, la sesión vence como máximo unos 35 minutos después de la última interacción.

## 6. Capturas antes y después

**Antes:** `docs/ux/capturas-r1/panel-<ancho>.webp`. **Después:** `docs/ux/capturas-r2/` (47 imágenes), a 320, 375, 768, 1024 y 1440 px.

| Captura | Escenario |
|---|---|
| `panel` | Primera pantalla, para comparar con el antes |
| `panel-completo` | Página entera |
| `panel-muchos`, `panel-respuestas-abiertas` | Nombres largos y muchas solicitudes |
| `panel-vacio` | Día sin citas |
| `panel-error` | Falla la consulta de respuestas |
| `panel-auxiliar` | Permisos de recepción |
| `panel-sin-citas-permiso` | Usuario sin `appointment:read` |
| `panel-desplegado`, `panel-volver` | Finalizadas abiertas; regreso desde una cita |

Todas usan datos ficticios, respuestas simuladas y la hora fijada en 13:20.

## 7. Resultados de pruebas y build

| Comprobación | Resultado |
|---|---|
| `npx ng test --no-watch` | 66 archivos y 623 pruebas aprobadas al cerrar R2 (primera entrega: 616; R1: 602) |
| `npx ng build` | Correcto, con avisos de tamaño de hojas de estilo que no impiden compilar |

Las pruebas nuevas cubren indicadores, próxima cita, lista del día, respuestas confirmadas y rechazadas, vencidas, sin contacto, pendientes, errores, permisos, navegación y separación entre estado y respuesta.

Las siete pruebas del cierre cubren la cita confirmada por el personal, el intervalo, la pestaña oculta, las consultas simultáneas, el fallo con recuperación, la limpieza al salir y el usuario sin permiso del Panel.

**Corrección de seguridad (sección 5.2).** Tras el cambio, la aplicación completa tiene 68 archivos y 650 pruebas aprobadas (R3: 640), y el build es correcto. Hay diez pruebas nuevas y se reescribió la de pestaña oculta, porque antes exigía consultar al volver y ahora debe exigir lo contrario.

| Tipo | Qué se comprobó |
|---|---|
| Pruebas automáticas con reloj simulado | Los diez puntos pedidos, incluido el 401 con el interceptor real |
| Chrome real, con ratón y con táctil | Clics, toques y teclas auténticos, reloj acelerado 60 veces y servidor simulado que vence a los 30 minutos. Tras 36 minutos sin nadie delante, la primera interacción recibió 401 y llevó a `/login`, sin más consultas |
| Ensayo de Spring | El efecto de cada consulta sobre la sesión |
| **No comprobado** | El vencimiento con el servidor y la base de datos reales |

Para comprobarlo en el entorno real: iniciar sesión con una cuenta de prueba, dejar el Panel visible 36 minutos sin tocar nada y hacer clic. Debe aparecer el inicio de sesión.

**Prueba ajustada.** La que comprobaba los enlaces del Panel ya no exige «Por confirmar» ni «Nuevo paciente», porque el diseño aprobado los retira. Las demás comprobaciones se conservan.

## 8. Validación responsive

Las 47 capturas se repitieron con los dos ajustes. En ellas: ningún desborde horizontal, texto cortado, contraste menor de 4,5:1, texto menor de 12 px ni control menor de 44 px. Nombres, horarios, estados y respuestas se ven en todos los anchos.

**Límites.** Se usó emulación en Chrome, no un teléfono físico. No se probó con lector de pantalla. No se ejecutó ninguna acción contra el backend real.

## 9. Problemas pendientes

| Pendiente | Requiere |
|---|---|
| **Resuelto:** los nombres seguían en pantalla al vencer la sesión. Ahora la aplicación se bloquea a los 5 minutos y cierra la sesión: ver `docs/seguridad/PROTECCION_GLOBAL_SESION_E_INACTIVIDAD.md` | Nada |
| Comprobar el vencimiento con el servidor real | Cuenta de prueba y 36 minutos |
| «Menores sin representante» solo da el total; no hay forma de listar esos pacientes | Backend |
| `/api/dashboard` podría incluir las respuestas y evitar la segunda consulta | Backend, opcional |

El regreso al Panel desde una cita y la fila común en Agenda se resolvieron en R3 (`docs/ux/R3_AGENDA_IMPLEMENTACION.md`).

## 10. Estado de Git

- Rama `feat/documents-professional-link`, HEAD `bfea902`, sin cambios preparados.
- Sin commits, push, merge ni PR.
- Los 208 archivos modificados o nuevos fuera de `frontend/src` y de las capturas conservan su contenido, comprobado por hash.
- En `frontend/src` solo cambiaron los archivos de la sección 2. Los servicios no se reiniciaron.

## 11. Resultado de Engram

Se guarda en el proyecto `consultorio-odontologico`, tema `sonrisa/r2-panel`, con los ajustes de cierre y lo que requiere backend o decisión.
