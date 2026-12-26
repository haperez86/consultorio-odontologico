# M14. Finanzas

Fecha: 2026-12-25. HEAD `b17224d`. Rol: DENTIST (`odontologo.demo@consultorio.test`). Frontend, backend y PostgreSQL locales reales. Datos ficticios.

**Estado: PARCIAL**

## Pruebas

| ID | Prueba | Resultado |
|---|---|---|
| M14-01 | Orden con precio personalizado | Aprobada: OT-000003 |
| M14-02 | Abono mayor que el saldo | Aprobada: 422, no se registra |
| M14-03 | Doble clic al registrar abono | Aprobada: un solo pago, RC-000005 |
| M14-04 | Comprobante | Aprobada: se muestra dentro de la aplicación |
| M14-05 | Revertir pago con motivo | Aprobada: saldo restaurado y pago conservado |

## Pendiente o no probado
Tarifas, gastos y sus comprobantes, laboratorios, reportes y exportación. Las reglas siguen en borrador (v1.1).

## Evidencia
`evidencias/m14/`

## ASSISTANT (`auxiliar.demo@consultorio.test`)

| ID | Prueba | Resultado |
|---|---|---|
| M14-A01 | Registrar abono | Aprobada: 201, RC-000006, sin opción de revertir |
| M14-A02 | Consultar gastos | Aprobada: 403 |

RC-000006 (1.000 COP ficticios) quedó activo sobre OT-000003.
