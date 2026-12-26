# Idempotencia de la creación de citas: migración V32 y cambios de contrato

Estado: implementado el 2026-12-26, sin commit. **V31 y V32 no están aplicadas en la base local.**

## Antes de usarlo en el entorno habitual
El frontend nuevo registra la operación antes de enviar. Contra un backend anterior (sin V32) **no se pueden crear citas**: el registro falla y no se envía nada. Backend y frontend deben actualizarse juntos (arrancar el backend nuevo aplica V31 y V32).

## Migración `V32__appointment_operation.sql`
- Tabla nueva `appointment_operation`; no modifica datos ni tablas existentes. Guarda usuario, clave, paciente, hora de inicio, huella SHA-256 de la solicitud, estado y cita. No guarda motivo ni notas.
- Estados: `PENDING`, `COMPLETED`, `ABANDONED`. Un estado resuelto es definitivo y la identidad de la operación no cambia (disparador).
- Unicidad: `(actor_id, idempotency_key)`, una cita por operación y **una sola operación pendiente por usuario y paciente**.
- Retención: una pendiente no se borra nunca; una resuelta, solo pasados 90 días desde su resolución (disparador). La aplicación no tiene `DELETE` ni `TRUNCATE`.
- No hay limpieza automática. Purga manual, solo por el propietario del esquema:

```sql
DELETE FROM appointment_operation WHERE state <> 'PENDING' AND resolved_at < now() - interval '90 days';
```

- Reversión: no hay migración de reversión. Volver atrás exige el backend y frontend anteriores; la tabla puede quedar sin uso.

## Contrato
Todos exigen `appointment:write` y solo ven las operaciones del propio usuario.

| Método y ruta | Resultado |
| --- | --- |
| `PUT /api/appointments/operations/{clave}` (cuerpo de cita) | 201 registrada; 200 ya existía; 409 `IDEMPOTENCY_MISMATCH` u `OPERATION_PENDING` |
| `GET /api/appointments/operations` | Pendientes y terminadas sin reconocer (máximo 50, pendientes primero) |
| `GET /api/appointments/operations/{clave}` | `{key, patientId, startsAt, state, appointmentId, appointmentStatus}`; 404 si no existe o es de otro usuario |
| `POST …/{clave}/abandon` | `ABANDONED`, o `COMPLETED` si ya había creado la cita |
| `POST …/{clave}/ack` | 204; deja de listarse |
| `POST /api/appointments` con `idempotencyKey` (opcional) | 201 creada; 200 repetición (cita tal como está hoy); 409 `OPERATION_UNKNOWN`, `OPERATION_ABANDONED` o `IDEMPOTENCY_MISMATCH` |

Sin `idempotencyKey` el comportamiento es el anterior (y sin protección). Los errores pueden traer `code` en el `ProblemDetail`. Un rechazo antes de guardar (p. ej. franja ocupada) deja la operación pendiente; el frontend la abandona.

## Comportamiento en pantalla
- La lectura previa de la agenda y las deducciones por horario se sustituyen por la consulta de la clave.
- Sin confirmar: comprobar, reenviar lo mismo (misma clave) o descartar. Para cambiar datos hay que descartar.
- Cita cancelada: advertencia, no se anuncia como guardada y exige pulsar «Entendido».
- Reprogramada o «No asistió»: la operación sigue siendo exitosa y se indica.
- Tras recargar o iniciar sesión, el aviso muestra fecha y hora, nunca el paciente.

## Límites conocidos
- Si se sale o recarga mientras se registra, puede quedar una pendiente que nunca se envió; aparece como «envío sin terminar» y se descarta a mano.
- Solo se probó con PostgreSQL desechable y datos sintéticos.
