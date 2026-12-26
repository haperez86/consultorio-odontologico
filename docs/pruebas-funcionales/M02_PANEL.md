# M02. Panel

Fecha: 2026-12-25. HEAD `b17224d`. Rol: ADMIN (`admin@consultorio.test`). Frontend, backend y PostgreSQL locales reales, sin respuestas simuladas salvo donde se indica.

**Estado: PARCIAL** (lo probado con ADMIN pasó contra el backend real; ADMIN y ASSISTANT probados; el contenido del panel de DENTIST no se revisó)

| ID | Prueba | Resultado |
|---|---|---|
| M02-01 | Estado vacío | Aprobada: 0 citas y sin próxima cita |
| M02-02 | Crear una cita para hoy y volver | Aprobada: contador en 1, próxima cita 20:00 y estado Programada |
| M02-03 | Indicadores desde el backend | Aprobada: `GET /api/dashboard` 200 |
| M02-04 | API caída (petición abortada desde el navegador) | Aprobada: aviso y botón Reintentar |

Sin probar: avisos de respuestas de pacientes (no hay respuestas) y menores sin representante.

Evidencias: `evidencias/m02/`.

La persistencia se comprobó recargando y consultando la API, no leyendo PostgreSQL directamente.

## ASSISTANT (`auxiliar.demo@consultorio.test`)

| ID | Prueba | Resultado |
|---|---|---|
| M02-A01 | Panel con la cita del día y la próxima cita | Aprobada |
