# Propuesta técnica: idempotencia en la creación de citas

> **Actualización 2026-12-26:** la propuesta se aprobó y se implementó con cambios (las operaciones pendientes no se eliminan nunca). El contrato y la migración vigentes están en `IDEMPOTENCIA_CITAS_V32.md`; lo que sigue se conserva como registro del análisis.

Estado al redactarla (ya superado): propuesta pendiente de aprobación, sin cambios en contratos, backend, frontend ni base de datos.

## 1. Arquitectura actual

- `POST /api/appointments` (permiso `appointment:write`) recibe `AppointmentController.CreateRequest`: paciente, servicio, motivo, inicio, duración y notas.
- `AppointmentService.create` es una transacción: valida paciente y servicio, inserta la cita, el recordatorio y el evento, audita y publica `AppointmentMessageEvent`, que atiende `MessagingService`.
- La única defensa en la base es `appointment_no_overlap` (V11): impide dos citas activas superpuestas.
- El frontend (cambios de D-M03, sin commit) guarda lo «sin confirmar» **en memoria** y lo resuelve consultando la agenda.
- Finanzas ya usa idempotencia: `IdempotencyGuard` (bloqueo consultivo por clave y 409 `IDEMPOTENCY_MISMATCH`) en pagos, órdenes, gastos y pagos a laboratorio.

## 2. Problema y causa

La operación no tiene identidad. El servidor no puede distinguir un reintento de una solicitud nueva, y el navegador solo puede inferir el resultado por paciente y horario:

- al cerrar la sesión o recargar se pierde el estado;
- una cita del mismo paciente y horario creada por otra persona parece propia;
- si la cita no aparece, no hay prueba de que no vaya a guardarse después.

## 3. Diseño recomendado

**La operación se registra en el servidor antes de crear la cita.** El cliente genera un UUID por operación y la recorre así:

1. **Registrar** la operación (`PENDING`). Si esta respuesta se pierde, todavía no se envió ninguna cita.
2. **Crear** la cita con la clave. En la misma transacción pasa a `COMPLETED`.
3. **Confirmar recepción** cuando el navegador recibe la respuesta.

Desde cualquier sesión o dispositivo, el mismo usuario puede listar sus operaciones sin confirmar. Ante la duda puede **abandonar** la clave: el servidor responde con la cita ya creada, o marca `ABANDONED` y desde entonces rechaza esa clave, aunque la petición original llegue tarde. Esa es la evidencia que hoy falta.

```
PENDING ──crear──▶ COMPLETED   (final)
PENDING ──abandonar──▶ ABANDONED   (final)
```

| Alternativa | Por qué no basta |
|---|---|
| Clave solo en el `POST`, como en finanzas | Al recargar o cambiar de equipo el navegador olvida la clave, y con ella cómo preguntar |
| Guardar la clave en `localStorage` | No cubre otro equipo ni datos del navegador borrados, y deja rastro en equipos compartidos |
| Comparar paciente y horario (actual) | No identifica la solicitud |

**Coste:** una petición más antes de crear. Si se prefiere un alcance menor, la primera alternativa resuelve reintentos dentro de la pestaña, pero **no** los escenarios 4, 5 y 12.

## 4. Cambios en la API

| Endpoint | Cambio | Respuestas |
|---|---|---|
| `PUT /api/appointments/operations/{key}` | Nuevo. Cuerpo igual a `CreateRequest` | 201 registrada; 200 ya existía igual; 409 clave con otros datos |
| `POST /api/appointments` | `CreateRequest` gana `UUID idempotencyKey`, opcional | 201 creada; 200 repetición; 409 `IDEMPOTENCY_MISMATCH`, `OPERATION_UNKNOWN` u `OPERATION_ABANDONED` |
| `GET /api/appointments/operations` | Nuevo. Solo las propias, sin confirmar | clave, paciente, inicio, estado, `appointmentId` |
| `POST /api/appointments/operations/{key}/abandon` | Nuevo | `ABANDONED`, o `COMPLETED` con `appointmentId` |
| `POST /api/appointments/operations/{key}/ack` | Nuevo | 204 |

- Los cuatro primeros usos exigen `appointment:write` y CSRF como hoy.
- La respuesta de creación no cambia (`AppointmentView`). Una repetición devuelve **el estado actual** de la cita, que puede estar cancelada o reprogramada.
- Una repetición no crea recordatorio, evento, auditoría de creación ni mensaje nuevos.

**Servicios y entidades:** `AppointmentController`, `AppointmentService`, `AppointmentCommand.Create`, un repositorio nuevo `AppointmentOperationRepository` y la tabla nueva. El bloqueo consultivo de `IdempotencyGuard` se movería a `shared` para no depender de finanzas. `Appointment` no cambia.

## 5. Cambios en PostgreSQL

Tabla nueva `appointment_operation`. No guarda motivo ni notas: solo una huella SHA-256 de los datos normalizados (paciente, servicio, motivo, inicio a microsegundos, duración enviada, notas).

No sirve comparar contra la cita guardada, como hace finanzas: una cita se puede editar y reprogramar, y un reintento legítimo parecería distinto.

## 6. Migración propuesta (no creada)

`V32__appointment_operation.sql`, posterior a `V31`, que sigue sin aplicar en la base local.

```sql
CREATE TABLE appointment_operation (
    actor_id        uuid        NOT NULL REFERENCES app_user (id),
    idempotency_key uuid        NOT NULL,
    patient_id      uuid        NOT NULL REFERENCES patient (id),
    starts_at       timestamptz NOT NULL,
    request_hash    char(64)    NOT NULL,
    state           varchar(12) NOT NULL DEFAULT 'PENDING'
                    CHECK (state IN ('PENDING', 'COMPLETED', 'ABANDONED')),
    appointment_id  uuid        REFERENCES appointment (id) ON DELETE RESTRICT,
    created_at      timestamptz NOT NULL DEFAULT now(),
    acknowledged_at timestamptz,
    PRIMARY KEY (actor_id, idempotency_key),
    UNIQUE (appointment_id),
    CHECK ((state = 'COMPLETED') = (appointment_id IS NOT NULL))
);

CREATE INDEX appointment_operation_open ON appointment_operation (actor_id, created_at DESC)
    WHERE acknowledged_at IS NULL AND state <> 'ABANDONED';
```

## 7. Comportamiento del frontend

- Una clave por operación. Se reutiliza al reintentar los mismos datos.
- Cambiar paciente, servicio, fecha, hora, duración, motivo o notas obliga a abandonar la clave anterior y esperar la respuesta antes de generar otra.
- Al entrar en la aplicación o en Agenda consulta las operaciones sin confirmar y ofrece «Ver cita» o «Descartar el envío».
- Con una operación pendiente del mismo paciente, no envía otra hasta resolverla.
- Desaparece la inferencia por paciente y horario (`appointment-check.service.ts`).
- Un rechazo definitivo (400, 409 de franja) abandona la clave, para que una copia tardía no se guarde si la franja se libera.

## 8. Estrategia transaccional

Creación con clave, en una sola transacción (`READ COMMITTED`):

1. `pg_advisory_xact_lock` sobre (usuario, clave).
2. Leer la operación. Si no existe: `OPERATION_UNKNOWN`. Si la huella difiere: `IDEMPOTENCY_MISMATCH`. Si está abandonada: rechazar. Si está completada: devolver la cita, **antes** de revalidar paciente o servicio.
3. Ejecutar la creación actual.
4. Marcar `COMPLETED` con `appointment_id` y confirmar.

**Carreras.** Dos solicitudes con la misma clave esperan en el bloqueo; la segunda ve lo ya confirmado. `abandonar` usa el mismo bloqueo, así que gana uno de los dos y el otro ve el resultado. La clave primaria es la segunda barrera. Si la transacción falla o se corta la conexión, no queda cita ni cambio de estado: la operación sigue `PENDING`.

## 9. Riesgos y seguridad

- La clave va ligada al usuario autenticado: otro usuario no puede consultar ni repetir la operación.
- Los permisos se revisan también en las repeticiones.
- La tabla contiene el vínculo paciente-horario: mismo control de acceso que la agenda; no se escribe en logs.
- **Retención (decisión pendiente):** propuesta de 90 días para operaciones finales y 7 para `PENDING`. Purgar es seguro, porque una clave desconocida se rechaza. La limpieza necesita una tarea programada.
- **Límite:** la idempotencia evita repetir **una operación**. No impide que una persona cree a propósito otra cita distinta para el mismo paciente.
- Dos pestañas con formularios llenados por separado son dos operaciones; la franja igual la protege la restricción, y la segunda ve la pendiente de la primera.
- Otra persona no ve tus operaciones pendientes; solo ve las citas ya creadas.

## 10. Pruebas de aceptación

Datos sintéticos, PostgreSQL desechable.

| # | Escenario | Resultado esperado |
|---|---|---|
| 1 | Primera solicitud | 201; una cita, una operación `COMPLETED`, un recordatorio |
| 2 | Misma solicitud otra vez | 200 con el mismo id; sin filas, eventos ni mensajes nuevos |
| 3 | Respuesta perdida tras guardar | La operación figura `COMPLETED` con su cita |
| 4 | Reintento tras cerrar sesión | La lista muestra la cita; repetir la clave no duplica |
| 5 | Reintento tras recargar | Igual, sin nada guardado en el navegador |
| 6 | Dos solicitudes simultáneas, misma clave | Una cita; ambas reciben el mismo id |
| 7 | Misma clave, datos distintos | 409 `IDEMPOTENCY_MISMATCH`; original intacta |
| 8 | Otra persona ocupa el horario | 409 de franja; la operación no se da por creada |
| 9 | La petición llega tarde, ya abandonada | `OPERATION_ABANDONED`; ninguna cita |
| 10 | Error definitivo antes de guardar | Sin cita; sigue `PENDING` hasta abandonarla |
| 11 | Conexión cortada durante la transacción | Sin cita parcial; reintentar la misma clave crea una sola |
| 12 | Recuperar tras iniciar sesión de nuevo | El mismo usuario la ve; otro usuario no |
| — | Abandonar y crear a la vez | Uno de los dos resultados, nunca ambos |
| — | Cliente sin clave | Comportamiento actual |

## 11. Compatibilidad

- `idempotencyKey` es opcional: los clientes anteriores siguen igual y **sin protección**.
- Orden de despliegue: base y backend primero, frontend después.
- Hacer obligatoria la clave sería un cambio posterior, con su propia aprobación.

## 12. Criterios para aprobar la implementación

1. Aprobar el diseño de dos pasos (o elegir el alcance menor y aceptar lo que no cubre).
2. Aprobar los cambios de contrato de la sección 4 y la migración `V32`.
3. Definir la retención.
4. Decidir cuándo se aplica `V31`, previa a `V32`.
5. Para dar por terminado: las pruebas de la sección 10, pruebas de concurrencia contra PostgreSQL real, revisión independiente y verificación en navegador.

## Segunda revisión independiente

Revisión de solo lectura de los dos últimos cambios de D-M03 (2026-12-26). El revisor ejecutó la suite del frontend (87 archivos, 1143 pruebas, todas pasan); los hallazgos salen de leer el código y **no se reprodujeron en ejecución**.

| Cambio o tema | Resultado |
|---|---|
| Descartar el reintento pendiente tras un éxito | Correcto |
| Ignorar citas que ya existían (`known`) | Evita dar por guardada una cita anterior, pero deja el bloqueante |
| Bloqueo del envío | Sin evasión en una pestaña; bloquea de más |
| Recuperación del resultado | No aprobada |
| Cierre de sesión, recarga, dos pestañas | Sin más que los límites ya aceptados (ver nota) |

**Bloqueante.** Si la lista del día no se había leído al enviar, el paciente ya tenía a esa hora una cita cancelada y la petición no llegó, «Comprobar» responde siempre `unclear`. No se puede reenviar ni cerrar el aviso; solo se sale recargando o cerrando la sesión, y eso pierde la protección. No genera duplicados.

**Menores**
- Si tras «no aparece» otra cita ocupa parte de la franja pero empieza más tarde, el reenvío recibe 409 y vuelve a «no aparece»; cambiar la hora está bloqueado.
- Una cita del mismo paciente y horario creada y cancelada por otra persona después de cargar el día se informa como guardada.
- Un comentario en `appointment-form.page.ts` («never can be now») no es cierto si la primera cita se guardó y luego se canceló.
- Un 409 tardío del primer intento, después de un reenvío exitoso, vuelve a mostrar «No se guardó».

**Hallazgo descartado.** El revisor señaló que el temporizador de 60 s podría mostrar un aviso en una sesión nueva. Al cerrarse la sesión, el interceptor completa la petición (`takeUntil(lock.ended$)`) y ese cierre cancela el temporizador.

**Actualización.** El bloqueante se corrigió después en el frontend (ver `M03_AGENDA.md`); la segunda revisión de esa corrección la aprobó.

**Relación con la propuesta.** Con la clave de operación desaparece la inferencia por paciente y horario, y «abandonar» siempre da una salida: resuelve el bloqueante y los dos primeros menores.
