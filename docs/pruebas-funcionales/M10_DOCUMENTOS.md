# M10. Documentos

Fecha: 2026-12-25. HEAD `b17224d`. Rol: DENTIST (`odontologo.demo@consultorio.test`). Frontend, backend y PostgreSQL locales reales. Datos ficticios.

**Estado: PARCIAL**

## Pruebas

| ID | Prueba | Resultado |
|---|---|---|
| M10-01 | Crear borrador, guardar y ver vista previa | Aprobada |
| M10-02 | Emitir, revisar con lista de 12 puntos y aprobar | Aprobada: aprobar está deshabilitado hasta completar la lista |
| M10-03 | Anular con motivo | Aprobada: conserva PDF y firmas |
| M10-04 | Formatos disponibles para emitir | Solo el consentimiento DEMO, de 19 plantillas |

## Pendiente o no probado
Plantillas y versiones, reglas por servicio, devolver para corrección, y los 11 formatos que no caben en su área de firma.

## Evidencia
`evidencias/m10/`

## ASSISTANT (`auxiliar.demo@consultorio.test`)

| ID | Prueba | Resultado |
|---|---|---|
| M10-A01 | Documento firmado, su PDF y la pantalla de documentos | Aprobada: 403 y «Sin acceso» |
