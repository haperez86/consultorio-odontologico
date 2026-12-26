# M15. Configuración

Fecha: 2026-12-25. HEAD `b17224d`. Rol: ADMIN (`admin@consultorio.test`). Frontend, backend y PostgreSQL locales reales, sin respuestas simuladas salvo donde se indica.

**Estado: PARCIAL**

| ID | Prueba | Resultado |
|---|---|---|
| M15-01 | Profesionales | Lista dos perfiles DEMO; no se modificaron |
| M15-02 | Servicios | Lista seis; ninguno tiene tarifa validada ni duración |
| M15-03 | Datos del consultorio | La API responde; no hay pantalla |
| M15-04 | Horarios | No existen |

Sin probar: altas y ediciones. Evidencias: `evidencias/m15/`.

La persistencia se comprobó recargando y consultando la API, no leyendo PostgreSQL directamente.
