# M04. Pacientes

Fecha: 2026-12-25. HEAD `b17224d`. Rol: ADMIN (`admin@consultorio.test`). Frontend, backend y PostgreSQL locales reales, sin respuestas simuladas salvo donde se indica.

**Estado: PARCIAL**

| ID | Prueba | Resultado |
|---|---|---|
| M04-01 | Formulario vacío | Aprobada: lista los campos faltantes |
| M04-02 | Alta de adulto y de menor | Aprobada: 201 y persiste |
| M04-03 | Documento duplicado | Aprobada: «Posible paciente duplicado», sin crear |
| M04-04 | Edición | Aprobada: `PUT` 200 y persiste |
| M04-05 | Búsqueda sin coincidencias | Aprobada |
| M04-06 | Salir con cambios sin guardar | Aprobada: avisa |
| M04-07 | Representante y consentimiento dado por él | Aprobada: 201 y persiste |
| M04-08 | Inactivar (motivo corto rechazado) y reactivar | Aprobada |
| M04-09 | Consentimiento del menor | No existe el asentimiento (RF-040) |

## Defectos

| ID | Prioridad | Pasos y resultado | Esperado | Propuesta |
|---|---|---|---|---|
| D-M04-01 | P3 | La ficha de un inactivo ofrece «Nueva cita»; la pantalla siguiente la bloquea | Ocultar o deshabilitar | Condicionar el botón al estado |

Sin probar: aislamiento entre usuarios pacientes (no hay portal de paciente) y filtro «Inactivos» con pacientes inactivos.

Datos: `QA-FUNC-SONRISA-Ana`, `-Menor`, `-Beto` y `-Acudiente`. Beto queda activo. Evidencias: `evidencias/m04/`.

La persistencia se comprobó recargando y consultando la API, no leyendo PostgreSQL directamente.

## DENTIST
Ve la ficha sin botones de edición. Crear paciente con cuerpo válido: 403.

## ASSISTANT (`auxiliar.demo@consultorio.test`)

| ID | Prueba | Resultado |
|---|---|---|
| M04-A01 | Alta de paciente | Aprobada: 201 |
| M04-A02 | Filtro Activos, Inactivos y Todos | Aprobada, sin pacientes inactivos en ese momento |
| M04-A03 | Búsqueda por nombre | Aprobada |
