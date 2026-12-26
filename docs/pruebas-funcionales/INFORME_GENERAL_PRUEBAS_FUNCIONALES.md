# Informe general de pruebas funcionales

Fecha: 2026-12-25. Rama `feat/documents-professional-link`, HEAD `b17224d`. Roles: ADMIN, DENTIST y ASSISTANT contra frontend, backend y base locales. La persistencia se comprobó por interfaz y API, no leyendo PostgreSQL.

> **Actualización 2026-12-26.** Los totales corresponden a las pruebas del 2026-12-25 y se recontaron: coinciden. Las secciones «Defectos», «Correcciones» y «Siguiente bloque» reflejan el estado actual. Las correcciones están **sin commit** y V31 y V32 no están aplicadas en la base local.

> El estado por módulo más reciente está en `COMPLEMENTO_PRUEBAS_2026-12-26.md`.

## Totales

| Módulos | Cantidad |
|---|---|
| Revisados | 18 |
| Aprobados E2E real | 0 |
| Aprobados solo API y PostgreSQL | 0 |
| Parciales | 18 |
| Fallidos o bloqueados | 0 |

Ninguno se aprueba completo: a todos les queda algo sin probar.

Pruebas con identificador en las tablas: **79 aprobadas, 4 fallidas y 15 sin veredicto** (observaciones, funciones inexistentes o no verificadas). No incluye las comprobaciones escritas como texto. Lo no ejecutado está en «Pendiente» de cada informe.

## Defectos

| Prioridad | Cantidad | Defectos |
|---|---|---|
| P0 | 0 | |
| P1 | 0 abiertos | D-M08-01 corregido; falta repetir la prueba en el entorno local |
| P2 | 4 abiertos | D-M03-02 cita en el pasado; D-M03-03 cita a las 03:00; D-M06-01 la corona oculta conductos; D-M16-01 dos cuentas DENTIST |
| P3 | 5 abiertos | D-M01-01, D-M03-05, D-M04-01, D-M09-01, D-M16-02 |

**Corregidos (sin commit):** D-M08-01, D-M06-02, D-M03-01 y D-M03-04 (recuperación e idempotencia de citas, detectado después; ver `IDEMPOTENCIA_CITAS_V32.md`).

## Funciones ausentes
Asentimiento del menor (RF-040), horarios del consultorio (RF-004), recuperación de acceso (RF-001), pantallas de datos del consultorio y de auditoría. La firma remota está deshabilitada.

## Decisiones del odontólogo
Convivencia de registros de pieza completa, banda de alertas, formatos de consentimiento (solo el DEMO se puede emitir), horarios, citas en fecha pasada, tarifas y duraciones, y validación de la especificación v1.1.

## Correcciones para autorizar, en orden
1. D-M03-02 y D-M03-03 (requieren decidir citas pasadas y horario).
2. D-M06-01 (requiere decisión del odontólogo).
3. D-M16-01 (desactivar una cuenta).
4. Los P3.

## Siguiente bloque recomendado
Guardar las correcciones en commits, aplicar V31 y V32 con respaldo previo, repetir M08-02 y completar lo que quedó sin probar: atención desde una cita en recepción, consentimiento de un menor con representante, gastos y reportes, y la simulación de WhatsApp.

## ¿Qué tan cerca está?
**Piloto con datos ficticios:** cerca. Los flujos centrales probados funcionan; antes conviene aplicar las correcciones y probar la atención desde recepción.

**Uso real:** todavía no. Faltan formatos aprobados, decisiones clínicas y del consultorio, y validación profesional y legal. Respaldos y despliegue no se evaluaron. Este informe no declara a Sonrisa lista para producción.

## Datos que quedaron en la base
Pacientes `QA-FUNC-SONRISA-Ana`, `-Beto`, `-Menor`, `-Caro` y el representante `-Acudiente`, con sus citas, historias y un documento anulado. Finanzas: OT-000003, RC-000005 revertido y RC-000006 activo. No se borró nada ni se envió nada al exterior.

## Matriz de permisos

Fuente: permisos que devuelve `/api/auth/me` a cada cuenta. Las filas no probadas en la interfaz reflejan la configuración, no una prueba.

| Operación | ADMIN | DENTIST | ASSISTANT |
|---|---|---|---|
| Ver panel | Sí | Sí | Sí |
| Ver agenda | Sí | Sí | Sí |
| Crear o cambiar citas | Sí | No | Sí |
| Iniciar atención desde cita | No | Sí | No |
| Ver pacientes | Sí | Sí | Sí |
| Crear o editar pacientes | Sí | No | Sí |
| Inactivar paciente | Sí | No | No |
| Registrar privacidad y representantes | Sí | No | Sí |
| Ver historia clínica | No | Sí | No |
| Escribir y cerrar historia | No | Sí | No |
| Emitir, firmar y anular documentos | No | Sí | No |
| Gestionar plantillas | Sí | Sí | No |
| Ver finanzas | Sí | Sí | Sí |
| Registrar abonos | Sí | Sí | Sí |
| Revertir abonos | Sí | Sí | No |
| Gastos | Sí | Sí | No |
| Gestionar servicios | Sí | No | No |
| Usuarios y auditoría | Sí | No | No |
| WhatsApp (mensajes) | Sí | No | No |
