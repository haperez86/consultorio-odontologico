# M03. Agenda y citas

Fecha: 2026-12-25. HEAD `b17224d`. Rol: ADMIN (`admin@consultorio.test`). Frontend, backend y PostgreSQL locales reales, sin respuestas simuladas salvo donde se indica.

**Estado: PARCIAL**

| ID | Prueba | Resultado |
|---|---|---|
| M03-01 | Crear cita con servicio | Aprobada: 201 |
| M03-02 | Solapamiento | Aprobada: 409 y mensaje claro |
| M03-03 | Marcar pendiente, reprogramar, confirmar y cancelar con motivo | Aprobada: persiste con historial y enlace a la cita anterior |
| M03-04 | Cita para paciente inactivo | Aprobada: la pantalla lo bloquea |
| M03-05 | Vista semanal | Aprobada: oculta canceladas y reprogramadas y lo informa |
| M03-06 | Cambiar la dirección de `/agenda/nueva` a otro paciente sin recargar | **Fallida** |

## Defectos

| ID | Prioridad | Pasos y resultado | Esperado | Propuesta |
|---|---|---|---|---|
| D-M03-01 | P2 | Abrir `/agenda/nueva?patientId=A` y cambiar a `B` con la API de historial: la dirección dice B y la pantalla sigue en A. No se encontró un camino normal de clics | Mostrar el paciente de la dirección | Reaccionar al cambio del parámetro |
| D-M03-02 | P2 | Se crea una cita con fecha 24 días atrás sin aviso, y queda con un recordatorio programado | Rechazar o pedir confirmación (requiere decisión) | Validar la fecha |
| D-M03-03 | P2 | Se crea una cita a las 03:00 sin aviso. No existe horario del consultorio (RF-004) | Respetar el horario | Definir horario |
| D-M03-05 | P3 | El historial muestra `RESCHEDULE_CREATE` y `RESCHEDULE_CREATED` | Texto en español | Traducir los códigos |

Sin probar: edición sin reprogramar (una cita Programada no la ofrece), filtros combinados, vistas Día, Mes y Lista, atención desde la cita.

Datos: citas de `QA-FUNC-SONRISA-Ana` y `-Beto`. Evidencias: `evidencias/m03/`.

La persistencia se comprobó recargando y consultando la API, no leyendo PostgreSQL directamente.

## DENTIST
Crear cita con cuerpo válido: 403. Una cita Programada no le ofrece acciones. No se probó atender (requiere recepción).

## ASSISTANT (`auxiliar.demo@consultorio.test`)

| ID | Prueba | Resultado |
|---|---|---|
| M03-A01 | Crear cita | Aprobada: 201 |
| M03-A02 | Pendiente, confirmar y pasar a recepción | Aprobada: tres transiciones 200 y persiste |
| M03-A03 | Iniciar atención | No se ofrece a la auxiliar |

Evidencia: `evidencias/m03/M03-03-recepcion-auxiliar.png`.

## Corrección de D-M03-01 (2026-12-25)

**Estado del defecto: corregido en el árbol de trabajo, sin commit.** M03 sigue en PARCIAL; D-M03-02, -03 y -05 siguen abiertos.

**Causa raíz:** el paciente llega en `?patientId=` y se leía una sola vez al crear la pantalla. Al cambiar solo ese parámetro, Angular reutiliza el componente. El mecanismo de R5.3 solo comparaba el `:id` de la ruta.

**Corrección:** `IdentityReuseStrategy` admite además un parámetro de consulta (`byQueryIdentity`), activado en `/agenda/nueva`: otro paciente crea otra pantalla. Las lecturas de la anterior se cancelan, hay estado «Cargando paciente…», no se guarda durante la carga ni dos veces, se comprueba el paciente antes de guardar y una respuesta de guardado tardía no mueve la pantalla.

| ID | Prueba | Resultado |
|---|---|---|
| M03-F01 | A, cambiar a B y volver a A sin recargar | Aprobada |
| M03-F02 | Respuesta de A retrasada | Aprobada: no aparece en B |
| M03-F03 | Ir a otro módulo y volver | Aprobada |
| M03-F04 | Guardar con doble clic tras los cambios | Aprobada: un POST y la cita queda con B en PostgreSQL |
| M03-F05 | Solicitudes duplicadas | Aprobada: una lectura del paciente por cambio |
| M03-F06 | Lo escrito para A no pasa a B | Aprobada |

- **Antes:** 4 pruebas nuevas fallaban y 8 pasaban. **Después:** frontend 1101 de 1101 y build correcto. Sin cambios de backend ni de API.
- Aplicación aislada (4201 y 8081) con PostgreSQL desechable.
- Limitación: si se cambia de paciente mientras se guarda, la cita de A se crea pero no hay aviso; aparece en la agenda.
- Al cambiar de paciente se descarta lo escrito, sin preguntar.

Evidencia: `evidencias/m03/M03-04` a `M03-07`.

## Complemento de D-M03-01: cambios sin guardar y guardados pendientes (2026-12-25)

Corregido en el árbol de trabajo, sin commit. No es D-M03-05 (entonces D-M03-04), que sigue abierto. Sustituye las dos limitaciones anotadas arriba.

**Causas.** (1) La pantalla no usaba la protección común de formularios y, al cambiar solo `?patientId=`, el enrutador no consultaba la guarda. (2) La respuesta de un guardado enviado se ignoraba si la pantalla ya no existía.

**Solución.** `UnsavedChanges` con `unsavedChangesGuard` (también al cambiar de paciente) y `ClinicalWrites`, extendido para citas: avisos sin nombre del paciente, «Ver cita», «Volver a intentarlo» (recupera lo escrito para A), «Revisar agenda».

| ID | Prueba | Resultado |
|---|---|---|
| M03-P01 | A con datos, cambiar a B, «Continuar editando» | Aprobada |
| M03-P02 | «Salir y descartar»: B vacío | Aprobada |
| M03-P03 | Formulario limpio: sin pregunta | Aprobada |
| M03-P04 | Atrás del navegador con datos | Aprobada |
| M03-P05 | Cambiar a B durante el guardado de A, éxito tardío | Aprobada: cita solo de A, con aviso |
| M03-P06 | Error real del backend (franja ocupada) y reintento | Aprobada |
| M03-P07 | Respuesta 504 simulada | Aprobada: «sin confirmar» |
| M03-P08 | Doble clic | Aprobada: un POST por operación |
| M03-P09 | «Ver cita» con B a medio escribir | Aprobada (solo prueba automática) |
| M03-P10 | Éxito posterior a los 60 s | Aprobada (solo prueba automática) |

Verificación independiente: dos hallazgos (M03-P09 y M03-P10), corregidos con prueba en rojo y luego en verde. Frontend 1114 de 1114; build correcto. Sin cambios de backend. Evidencia: `evidencias/m03/M03-08` a `M03-13`.

Pendientes menores señalados por el verificador: un error que llega mientras se pregunta deja aviso aunque se permanezca; «Volver a intentarlo» no hace nada si el formulario de A ya tiene cambios; ventana muy estrecha en la que un éxito puede redirigir a la cita mientras carga otra pantalla; el temporizador de 60 s de `ClinicalWrites` puede sobrevivir al bloqueo de sesión (comportamiento anterior).

## Cierre de D-M03 (2026-12-25)

Corregido en el árbol de trabajo, sin commit. D-M03-05 (códigos `RESCHEDULE_*` sin traducir, P3) sigue abierto y no se tocó.

| Punto | Causa | Corrección |
|---|---|---|
| Reintento con cambios nuevos | No se hacía nada, sin explicarlo | Se muestra el intento anterior y se elige: mantener o reemplazar. Nunca se envía solo |
| Éxito durante otra navegación | Solo se miraba la pregunta abierta, no la navegación en curso | No se mueve la pantalla; queda el aviso |
| Error con la pregunta abierta | Aviso y mensaje a la vez | El error se lee en la pregunta; aviso solo si se sale sin haberlo leído |
| Sin confirmar | Se podía reenviar | Bloqueado hasta «Ya revisé la agenda» |
| Temporizador y sesión | Sin defecto: el cierre de sesión cancela la petición y el temporizador | Solo pruebas |

**Verificación independiente (segunda revisión).**
1. Confirmó las dos correcciones anteriores («Ver cita» y éxito posterior a 60 s).
2. Halló dos bloqueantes: el intento de A podía aplicarse a B elegido con «Cambiar paciente», y una respuesta tardía podía actuar sobre ese B. Corregidos; su revisión posterior los dio por resueltos.
3. En esa revisión halló una regresión de la corrección (editar durante el guardado permitía reenviar). Corregida bloqueando los campos, con prueba en rojo y en verde. **Este último cambio no tuvo otra revisión independiente.**

**Pruebas:** frontend 1130 de 1130; build correcto (aviso de tamaño previo en `agenda.page.scss`). Sin cambios de backend.

**Navegador aislado** (evidencia `M03-14` a `M03-21`): reintento limpio y con cambios, otro paciente, éxito durante otra navegación, error con la pregunta abierta, sin confirmar, cierre de sesión, bloqueo por inactividad (reloj simulado) y dos pestañas. Tras cerrar o bloquear no apareció ningún aviso en la sesión siguiente. En esos casos la petición se canceló antes de llegar al servidor, así que no se comprobó una cita guardada sin aviso.

**Observaciones abiertas**
- «Cambiar paciente» conserva motivo, hora y notas escritos para el paciente anterior (comportamiento previo; requiere decisión).
- Si el servidor guarda una cita y la sesión se cierra antes de responder, no habrá aviso: la sesión tiene prioridad.
- «Cerrar aviso» de un resultado sin confirmar desbloquea el envío.
- Tras un éxito posterior a 60 s, editar el formulario permite enviar otra cita; el backend rechaza la misma franja.
- Un 504 posterior a 60 s muestra aviso y panel a la vez.
- La prueba del temporizador no distingue por sí sola un temporizador sin limpiar de una petición cancelada.

## Verificación final de identidad, reintentos y sesiones (2026-12-26)

D-M03-04 es la verificación de identidad y reintentos descrita aquí. Los códigos `RESCHEDULE_*`, antes numerados D-M03-04, pasan a ser D-M03-05 y siguen abiertos sin cambios.

| Problema | Causa | Corrección |
|---|---|---|
| «Cambiar paciente» conservaba lo escrito | Solo cambiaba el paciente, no el formulario | Pregunta con `UnsavedChanges`; al confirmar, el formulario vuelve a como se abrió |
| «Cerrar aviso» desbloqueaba un resultado sin confirmar | El bloqueo dependía del aviso y de una marca local | Ese aviso no se puede cerrar; solo lo resuelve el servidor |

**Regla de resolución (sin cambios de backend).**
- «Comprobar si se creó» consulta la agenda. Una cita nueva del paciente en ese inicio, en cualquier estado, significa creada.
- Si no aparece no se prueba nada: solo se puede reenviar en el mismo horario, porque `appointment_no_overlap` impide dos citas activas superpuestas.
- Un 409 al reenviar solo desbloquea si otra cita ocupa ese instante.
- Si no se sabe si una cita cancelada o reprogramada es la de este envío, sigue bloqueado.

**Revisión independiente (solo lectura).** Bloqueo de campos y resultado sin confirmar: cuatro bloqueantes (cita cancelada o reprogramada duplicable; reemplazo del formulario durante un envío; «no se guardó» sobre algo sin confirmar; cualquier 409 desbloqueaba). La revisión posterior los dio por corregidos y halló dos más (cita cancelada anterior tomada como prueba; reintento pendiente tras un éxito). Ambos corregidos. La segunda revisión de esos dos cambios encontró un bloqueante abierto: un paciente puede quedar sin forma de reenviar (detalle en `PROPUESTA_IDEMPOTENCIA_CITAS.md`). El cambio de paciente por selector y URL fue aprobado.

**Pruebas:** frontend 1143 de 1143; build correcto (aviso de tamaño previo). Sin cambios de backend.

**Navegador y persistencia** (aplicación y PostgreSQL aislados, evidencia `M03-22` a `M03-29`): selector, atrás y adelante, llegada desde la ficha, doble clic, respuesta perdida tras confirmar en la base, petición que no llega, 504 con cancelación posterior, cierre de sesión, bloqueo por inactividad, dos pestañas y navegación durante el guardado. Resultado en la base: siete citas, todas de A, en horarios distintos, sin duplicados.

**Riesgos abiertos**
- El estado «sin confirmar» vive en memoria: cerrar la sesión o recargar lo olvida. La sesión nueva ve la cita en la agenda y en las franjas, y el mismo horario se rechaza, pero nada impide reservar **otro** horario.
- Cada pestaña lleva su propio bloqueo.
- Si la franja la ocupa otra cita que empezó antes del horario pedido y no aparece en la consulta, el paciente sigue bloqueado hasta terminar la sesión.
- Una cita del mismo paciente y horario creada por otra persona se toma como propia.
- Un 500 se trata como rechazo, no como resultado sin confirmar.

**Propuesta separada (requiere autorización, cambia contrato):** clave de idempotencia en `POST /api/appointments`, guardada con la cita, y consulta por esa clave. Permitiría resolver cualquier resultado, también tras cerrar sesión, sin guardar datos de pacientes en el navegador.

## Corrección del bloqueante de recuperación (2026-12-26)

**Causa:** si la agenda del día no se había leído al enviar, no se sabía qué citas ya existían. Una cancelada anterior dejaba el resultado en «no se puede saber», sin forma de reenviar.

**Corrección (solo frontend):** la agenda del día se lee justo antes de enviar. Si la lectura falla o no responde en 20 segundos, la cita **no se envía** y el formulario conserva lo escrito. El estado intermedio «no se puede saber» se eliminó. Guardar cuesta una consulta más y requiere poder leer la agenda.

**Revisión independiente:** aprobada, sin bloqueantes (por lectura y suite). **Pruebas:** frontend 1148 de 1148; build correcto (aviso de tamaño previo).

**Navegador y persistencia** (entorno aislado, `M03-30` a `M03-33`):

| Escenario | Resultado |
|---|---|
| Sin agenda cargada, cancelada previa, petición que no llega | «No aparece»; el reenvío crea la cita |
| Agenda cargada, cancelada previa, petición que no llega | La cancelada no cuenta; el reenvío crea la cita |
| Agenda ilegible o sin respuesta al enviar | Ningún envío |
| Guardada con respuesta perdida | Se reconoce como creada |
| Salir mientras se lee el día | Se envía y avisa el resultado |
| Sesión cerrada mientras se lee el día | Ningún envío ni aviso |

En la base: seis citas (dos canceladas previas y cuatro nuevas), sin duplicados.

**Menores abiertos:** al salir durante la lectura, el diálogo dice que los datos ya se enviaron cuando pueden tardar hasta 20 segundos; recargar en ese lapso no envía ni deja registro; en un reenvío, pulsar «Comprobar» durante la lectura puede dar por guardada una cita anterior cancelada y aun así crear la nueva; si otra cita ocupa parte de la franja y empieza más tarde, el reenvío queda en «no aparece».

## D-M03-04: ajustes finales de recuperación (2026-12-26)

Corregido en el árbol de trabajo, sin commit; solo frontend.

| Problema | Causa | Comportamiento actual |
|---|---|---|
| Al salir durante la lectura decía «ya se enviaron» | Lectura y envío contaban como un solo «guardando» | Fases separadas: leyendo, leída sin enviar, enviada |
| Salir o recargar durante la lectura | La lectura no se podía abandonar de forma explícita | Se avisa que no se envió; al salir no se envía nunca; con la pregunta abierta tampoco |
| «Comprobar» durante la lectura o repetido | El aviso no sabía que había algo en curso | Deshabilitado; la comprobación vence a los 20 s |
| Solape parcial quedaba en «no aparece» | Solo se miraba quién ocupaba el inicio | Conflicto: no prueba creación ni permite reenviar; se puede descartar a mano |

**Reglas nuevas.** Una cita cancelada nunca cuenta como creada: si ya estaba antes del envío se indica, y si apareció después se permite reenviar solo a mano y con advertencia. Las reprogramadas y sin asistencia nuevas sí cuentan como creadas. Un reenvío sin confirmar oculta el aviso anterior sin borrarlo: reaparece si el reenvío se rechaza.

**Pruebas:** frontend 1161 de 1161 (antes 1148); build correcto (aviso de tamaño previo).

**Revisión independiente con navegador** (PostgreSQL desechable): halló tres bloqueantes (comprobación sin respuesta, segundo aviso huérfano y una cita duplicada al rechazarse tarde un reenvío). Corregidos; los tres repetidos en navegador sin bloqueantes. **El último ajuste** (un rechazo tardío no desmiente una cita ya comprobada) **solo tiene prueba unitaria.** Evidencia: `M03-34` a `M03-43`.

**Base al final:** 31 citas de 25 pacientes, 29 no canceladas, ninguna activa repetida para el mismo paciente e inicio. Incluye el paciente con dos citas creado al reproducir el duplicado antes de corregirlo.

**Límites**
- Recargar o cerrar sesión olvida lo «sin confirmar»; sin idempotencia, un guardado tardío más una reserva nueva puede dar dos citas.
- Cada pestaña bloquea por su cuenta.
- Si el servidor rechaza un reenvío repetidamente, solo se puede reintentar ese horario hasta recargar.
- Tras «Atrás» durante la lectura y «Quedarme aquí», la dirección puede no coincidir con el paciente en pantalla.
- Un primer envío que se guarda tarde se reconoce al pulsar «Comprobar», no solo.
- No se probó el bloqueo por inactividad en navegador (sí el cierre de sesión), ni pantallas móviles, otros roles o tiempos de espera reales de red.

## D-M03-04: idempotencia de la creación de citas (2026-12-26)
Contrato y migración: `IDEMPOTENCIA_CITAS_V32.md`. Entorno: PostgreSQL desechable, puertos 8081 y 4201, datos `QA-FUNC-SONRISA-`.

| Escenario | Resultado observado | Evidencia |
| --- | --- | --- |
| Respuesta perdida tras guardar | Comprobar muestra «Se guardó»; una sola cita | M03-44, M03-45 |
| Recarga | El aviso vuelve con fecha y hora; al cerrarlo no reaparece | M03-46 |
| Cierre de sesión y nueva sesión | Nada visible sin sesión; al entrar vuelve y bloquea ese paciente | M03-47, M03-48 (360, 390, 768) |
| Abandono | Desaparece; un envío posterior con esa clave: 409 `OPERATION_ABANDONED`, sin cita | — |
| Otra sesión de navegador | Recupera la misma operación | M03-49 |
| Dos pestañas | La segunda es rechazada; ninguna cita | M03-50 |
| Error antes de guardar | Reenviar lo mismo crea una sola cita | M03-51 |
| Simultáneas, clave repetida, datos distintos | 201+200×4, una cita; 200; 409 `IDEMPOTENCY_MISMATCH` | — |
| Cancelada previa | No cuenta; se crea la nueva | — |
| La cita creada se canceló | Advertencia; «Entendido» desbloquea | M03-52, M03-53 (390) |
| Reprogramada / «No asistió» | Éxito histórico indicado | M03-54, M03-55 |

Controles de los avisos: 44 px y sin scroll horizontal a 360, 390 y 768 px; las capturas de escritorio son a 1366 px.
