# M18. Sesiones e inactividad

Fecha: 2026-12-25. HEAD `b17224d`. Rol: ADMIN (`admin@consultorio.test`). Frontend, backend y PostgreSQL locales reales, sin respuestas simuladas salvo donde se indica.

**Estado: PARCIAL** (lo probado con ADMIN pasó contra el backend real; la inactividad no se probó con ASSISTANT)

| ID | Prueba | Resultado |
|---|---|---|
| M18-01 | Cinco minutos sin actividad con dos pestañas | Aprobada: ambas quedan en «Sesión bloqueada» y la API responde 401 |
| M18-02 | Formulario a medias al bloquearse | Aprobada: el texto desaparece (decisión de seguridad) |
| M18-03 | Cerrar sesión y pulsar Atrás | Aprobada: vuelve a `/login` sin datos |
| M18-04 | Recargar con sesión | Aprobada: la conserva |

Sin probar: bloqueo durante un guardado y vencimiento de 30 minutos del servidor. Evidencias: `evidencias/m18/`.

La persistencia se comprobó recargando y consultando la API, no leyendo PostgreSQL directamente.

## DENTIST
Con un PDF abierto, a los 5 minutos se cierra el visor y la sesión termina.
