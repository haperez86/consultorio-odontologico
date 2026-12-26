# M17. WhatsApp

Fecha: 2026-12-25. HEAD `b17224d`. Rol: ADMIN (`admin@consultorio.test`). Frontend, backend y PostgreSQL locales reales, sin respuestas simuladas salvo donde se indica.

**Estado: PARCIAL**

| ID | Prueba | Resultado |
|---|---|---|
| M17-01 | Pantalla de estado | Aprobada: proveedor simulado, sin token ni número |
| M17-02 | Webhook sin credencial | Aprobada: 403 |
| M17-03 | Recordatorio de una cita | Se muestra como SIMULADO; no se ejecutó la simulación |

Sin probar: generación de mensajes, cola, confirmación y errores. No se envió nada ni se contactó a Meta. Evidencias: `evidencias/m17/`.

La persistencia se comprobó recargando y consultando la API, no leyendo PostgreSQL directamente.
