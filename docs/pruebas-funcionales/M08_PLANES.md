# M08. Planes de tratamiento

Fecha: 2026-12-25. HEAD `b17224d`. Rol: DENTIST (`odontologo.demo@consultorio.test`). Frontend, backend y PostgreSQL locales reales. Datos ficticios.

**Estado: PARCIAL.** D-M08-01 (P1) está corregido en el árbol de trabajo, sin commit; falta repetir M08-02 en el entorno local (ver «Corrección de D-M08-01»). La tabla de pruebas conserva el resultado original.

## Pruebas

| ID | Prueba | Resultado |
|---|---|---|
| M08-01 | Crear plan e ítem en la pieza 26 | Aprobada: 201 |
| M08-02 | Cancelar el ítem con motivo | **Fallida**: responde 200 y el motivo no aparece |
| M08-03 | Estado del plan sin ítems activos | Pasa a Cancelado |

## Defectos

| ID | Prioridad | Qué pasa (pasos en la prueba citada) | Esperado | Propuesta |
|---|---|---|---|---|
| D-M08-01 | P1 | I-05: se pide un motivo y el servidor lo descarta (`TreatmentPlanService`: «Reason is not stored») | Guardarlo o no pedirlo | Decisión del usuario; prioridad de la auditoría de cierre |

## Pendiente o no probado
Sesiones, ítems realizados desde una atención, cancelar el plan completo.

## Evidencia
Respuesta de la API y comentario en el código.

## Corrección de D-M08-01 (registrada el 2026-12-26)

- El motivo de cancelación se guarda en el historial (`treatment_event.reason`, migración `V31__treatment_event_reason.sql`) y se devuelve al consultarlo. Sigue siendo opcional, con máximo de 300 caracteres.
- Pruebas automatizadas: `TreatmentPlanApiTest` (incluye los casos con motivo, sin motivo y demasiado largo), sin fallas en el `verify` del 2026-12-26 con PostgreSQL desechable.
- **Pendiente:** V31 no está aplicada en la base local; M08-02 no se ha repetido por pantalla.
