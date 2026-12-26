# Cierre de módulos (sin M17)

Objetivo: cerrar lo pendiente de M01, M02, M03, M06, M10, M11, M13, M15, M16. Rama `feat/documents-professional-link`. Pruebas: `npx ng test --watch=false`, `./mvnw verify`.

## Specs
- S1 (M15): la administración puede ver y editar los datos del consultorio desde la aplicación; sin valores inventados.
- S2 (M15): horarios de atención.
- S3 (M13): leer un PDF largo no debe terminar en un bloqueo sin aviso; sin debilitar la regla de 5 minutos.
- S4 (M02): probar el aviso de menores sin representante.
- S5 (M01, M03, M06, M10, M11, M16): requieren decisión (ver `docs/PLAN_CIERRE_2026-12-26.md`, sección 3).

## Tasks
- T1 (S1, inline): hecho; sin commit
- T2 (S3, inline): hecho (aviso 30 s antes); sin commit
- T3 (S4, inline): hecho, el panel muestra el aviso
- T4 (S2): bloqueada, falta el horario del consultorio
- T5 (S5): bloqueada por decisiones

## Log
- L1 (2026-12-26): «necesito que empieces hacer los modulos hace falta menos M17»
- 2026-12-26: 90 archivos, 1169 pruebas del frontend sin fallas; build correcto; Edge a 1366/768/390/360 sin desbordes. Capturas en docs/pruebas-funcionales/evidencias/cierre (fuera de Git).
- 2026-12-26: M16 autorizado por el usuario (el administrador crea y restablece al odontólogo). Hecho, sin commit: DentistAccountWebTest 11/11, UserAdminIntegrationTest 9/9, frontend 90 archivos sin fallas. Riesgo aceptado: quien administra puede usar la contraseña temporal antes del cambio.
- 2026-12-26: M03 D-M03-02 (citas en el pasado) corregido por decisión del usuario: se rechazan al crear y reprogramar, con 5 minutos de margen. 135 pruebas de agenda, atención y mensajería sin fallas. Horario (D-M03-03): pendiente del consultorio.
- 2026-12-26: M15/M03 horario de atención (sin commit): configurable en «Datos del consultorio» (GET/PUT /api/clinic/hours, migración V33) y aviso no bloqueante al crear o reprogramar citas. Backend 1049/0 fallas (22 omitidas); frontend 92 archivos sin fallas; verificado en entorno desechable a 1366/768/390/360. Falta que el consultorio cargue sus horas. Las 68 fallas anteriores ya no aparecen; las 2 restantes eran falta de permiso CREATEROLE y ahora se omiten.
