# M09. Atenciones

Fecha: 2026-12-25. HEAD `b17224d`. Rol: DENTIST (`odontologo.demo@consultorio.test`). Frontend, backend y PostgreSQL locales reales. Datos ficticios.

**Estado: PARCIAL**

## Pruebas

| ID | Prueba | Resultado |
|---|---|---|
| M09-01 | Abrir atención y guardar notas | Aprobada |
| M09-02 | Salir con texto sin guardar | Aprobada: avisa y conserva el texto |
| M09-03 | Procedimiento con pieza 99 | Aprobada: 400 «La pieza dental no es válida» |
| M09-04 | Cerrar una atención vacía | Aprobada: no lo permite |
| M09-05 | Cerrar y agregar adenda | Aprobada: sin campos editables y la adenda persiste |

## Defectos

| ID | Prioridad | Qué pasa (pasos en la prueba citada) | Esperado | Propuesta |
|---|---|---|---|---|
| D-M09-01 | P3 | La condición de cierre aparece solo después de confirmar | Avisar antes | U-01, incluida en R5.4-C |

## Pendiente o no probado
Editar por API una atención cerrada, atender desde una cita (requiere recepción), examen odontológico.

## Evidencia
`evidencias/m09/`
