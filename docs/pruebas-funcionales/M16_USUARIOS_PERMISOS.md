# M16. Usuarios y permisos

Fecha: 2026-12-25. HEAD `b17224d`. Rol: ADMIN (`admin@consultorio.test`). Frontend, backend y PostgreSQL locales reales, sin respuestas simuladas salvo donde se indica.

**Estado: PARCIAL**

| ID | Prueba | Resultado |
|---|---|---|
| M16-01 | Lista de usuarios | Aprobada: cuatro cuentas DEMO |
| M16-02 | ADMIN sobre historia, odontograma, diagnósticos y línea de tiempo | Aprobada: 403, y la interfaz muestra «Sin acceso» |
| M16-03 | Consulta de auditoría | La API responde 200; no hay pantalla |

## Defectos

| ID | Prioridad | Pasos y resultado | Esperado | Propuesta |
|---|---|---|---|---|
| D-M16-01 | P2 | Hay dos cuentas DENTIST activas (`odontologo.demo` y `validacion.demo`) | Una sola | Desactivar una con autorización; la base no impone el límite |

Sin probar: cada operación de la matriz por separado. No se modificó ninguna cuenta. Evidencias: `evidencias/m16/`.

La persistencia se comprobó recargando y consultando la API, no leyendo PostgreSQL directamente.

## DENTIST
Usuarios, auditoría y mensajes de WhatsApp: 403. Crear paciente o cita: 403.

| ID | Prioridad | Qué pasa | Esperado |
|---|---|---|---|
| D-M16-02 | P3 | Sin permiso y con cuerpo vacío responde 400 y no 403: valida antes de autorizar. No permite crear nada | 403 |

## ASSISTANT (`auxiliar.demo@consultorio.test`)

| ID | Prueba | Resultado |
|---|---|---|
| M16-A01 | Usuarios, auditoría y mensajes | Aprobada: 403 |
| M16-A02 | Inactivar paciente, crear gasto, crear servicio, abrir historia | Aprobada: 403 en los cuatro |
