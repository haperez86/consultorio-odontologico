# Informe de estado del proyecto Sonrisa

Fecha: 2026-12-26. Rama `feat/documents-professional-link`, HEAD `b17224d`.

Este informe actualiza, sin reemplazarlos, la [auditoría de cierre](auditorias/AUDITORIA_CIERRE_PROYECTO.md) (2026-12-24) y el [informe de pruebas funcionales](pruebas-funcionales/INFORME_GENERAL_PRUEBAS_FUNCIONALES.md) (2026-12-25). Lo tomado de ellos no se volvió a verificar.

## 1. Conclusión

- **Piloto con datos ficticios:** cerca. Los flujos centrales probados funcionan.
- **Uso con pacientes reales:** todavía no. Faltan respaldo probado, entorno seguro, validación del odontólogo y pruebas completas.
- **Riesgo inmediato:** el trabajo de los últimos días está sin commit.

## 2. Lo que se hizo desde el informe de pruebas

Todo está en el árbol de trabajo, **sin commit**.

| Defecto | Prioridad | Qué se corrigió |
| --- | --- | --- |
| D-M08-01 | P1 | El motivo al cancelar un ítem del plan ahora se guarda (migración V31). `M08_PLANES.md` aún no lo refleja |
| D-M06-02 | P2 | El odontograma distingue «sin registro» de «sin hallazgos» |
| D-M03-01 | P2 | La cita nueva ya no conserva el paciente anterior; se protegen cambios sin guardar y guardados pendientes |
| D-M03-04 | — | Recuperación de citas sin respuesta e idempotencia de la creación (migración V32) |

Detalle de la idempotencia: [IDEMPOTENCIA_CITAS_V32.md](pruebas-funcionales/IDEMPOTENCIA_CITAS_V32.md). Pendiente de su aprobación.

## 3. Pruebas

| Prueba | Resultado (2026-12-26) |
| --- | --- |
| Frontend | 1161/1161 aprobadas; build correcto, con un aviso previo de tamaño en `agenda.page.scss` |
| Backend, agenda | Aprobadas |
| Backend, `verify` completo | 68 fallas que también ocurren sin el cambio de idempotencia. Causa no investigada |
| Navegador (idempotencia) | 12 escenarios correctos con PostgreSQL desechable |

Las 68 fallas se observaron en un entorno desechable. La línea base comparada incluía los demás cambios sin commit, así que **no se sabe si vienen del entorno, de V31 u otro cambio anterior, o del commit actual**. Las pruebas se repartían entre finanzas, documentos, mensajería, clínica y auditoría.

Módulos (informe del 2026-12-25): 18 revisados, **18 parciales**, ninguno aprobado por completo.

## 4. Defectos abiertos

| Prioridad | Defecto | Necesita decisión |
| --- | --- | --- |
| P2 | D-M03-02: se puede crear una cita en el pasado sin aviso | Sí |
| P2 | D-M03-03: se puede crear una cita a las 03:00; no hay horario del consultorio | Sí |
| P2 | D-M06-01: un registro de corona oculta conductos | Sí (odontólogo) |
| P2 | D-M16-01: hay dos cuentas DENTIST | No |
| P3 | D-M01-01, D-M03-05, D-M04-01, D-M09-01, D-M16-02 | — |

No quedan P1 abiertos en las pruebas funcionales, a condición de aprobar y aplicar la corrección de D-M08-01.

## 5. Pendientes P0 de cierre (auditoría del 2026-12-24)

| ID | Pendiente | Depende de |
| --- | --- | --- |
| M-01 | Proteger el código: commits y copia remota. Hoy hay 108 commits por delante de `origin/main` | Su autorización |
| M-02 | Respaldo automático y restauración probada | Base separada |
| M-03 | Roles verificados con backend real | Entorno de pruebas |
| M-04 | Cuenta y recuperación de acceso del odontólogo | Decisión y proveedor de correo |
| M-05 | HTTPS, cifrado y roles de base de datos | Infraestructura |
| M-06 | Flujos clínicos de extremo a extremo | Entorno de pruebas |
| M-07 | Odontograma y condiciones | Odontólogo |

M-03 y M-06 pueden haber avanzado con las pruebas del 2026-12-25, pero la auditoría no se ha vuelto a evaluar.

## 6. Dependencias externas

- **Odontólogo:** formatos de consentimiento, horarios, citas en fecha pasada, odontograma, tarifas y la especificación v1.1 (sigue en **borrador**).
- **Infraestructura:** dominio, HTTPS, cifrado y respaldos.
- **Meta:** WhatsApp está construido y apagado; nunca se probó con el servicio real ([auditoría](auditorias/AUDITORIA_WHATSAPP_ESTADO_ACTUAL.md)).

## 7. Funciones ausentes

Asentimiento del menor (RF-040), horarios del consultorio (RF-004), recuperación de acceso (RF-001), pantallas de datos del consultorio y de auditoría. La firma remota está deshabilitada.

## 8. Antes de seguir usando el entorno local

V31 y V32 **no están aplicadas** en la base local. El frontend actual no puede crear citas contra un backend sin V32: hay que reiniciar el backend (aplica ambas migraciones). Conviene respaldar la base antes.

## 9. Siguientes pasos recomendados

1. Aprobar la idempotencia y hacer commits ordenados con copia remota (M-01).
2. Investigar las 68 fallas del backend antes de dar por buena la suite.
3. Respaldar, reiniciar el backend y probar en el entorno local.
4. Reunir las decisiones del odontólogo para D-M03-02, D-M03-03 y D-M06-01.
