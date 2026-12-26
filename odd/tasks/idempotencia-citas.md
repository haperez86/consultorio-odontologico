# Idempotencia en la creación de citas
Rama: feat/documents-professional-link (sin commits). Base: `docs/pruebas-funcionales/PROPUESTA_IDEMPOTENCIA_CITAS.md`. Pruebas: backend `./mvnw test` en copia aislada con PostgreSQL desechable; frontend `ng test`.

## Specs
S1 «Registrar la operación en el servidor antes de crear la cita.»
S2 «Asociar una clave única con la identidad de la operación.» «Mantener la protección de identidad del paciente.»
S3 «Impedir ejecuciones duplicadas, incluso con solicitudes simultáneas.»
S4 «Recuperar el resultado original desde otra sesión.»
S5 «Si se abandona una operación, garantizar que no pueda guardarse posteriormente.»
S6 «Rechazar la reutilización de una clave con datos diferentes.»
S7 «Preservar citas históricas, cancelaciones y reprogramaciones.» «Una cita cancelada no se considera una creación exitosa.» «Un nuevo intento tras encontrar una cita cancelada requiere una acción manual y una advertencia.» «La existencia histórica de una cita debe distinguirse de la ocupación efectiva de un horario.»
S8 «Garantizar atomicidad y consistencia entre la clave y la cita.»
S9 Retención: «Operaciones resueltas: conservar sus claves durante 90 días.» «Operaciones pendientes o sin confirmar: no eliminarlas automáticamente mientras su resultado sea desconocido.» «Toda eliminación posterior debe seguir una política explícita y verificable.»
S10 «Documentar la migración V32 y los cambios de contrato.»
S11 Restricciones: no aplicar V31/V32 en la base local; no reiniciar el backend habitual; PostgreSQL desechable; sin commits, push, merge, despliegues ni cambio de rama.

## Tasks
T1 V32, repositorio, servicio, endpoints (S1-S9) — inline — hecho (sin commit)
T2 Pruebas de integración y concurrencia (S1-S9) — inline — hecho (sin commit)
T3 Frontend: registrar, enviar con clave, recuperar, abandonar (S1,S4,S5,S7) — inline — hecho (sin commit)
T4 Navegador, revisión independiente, documentación (S10) — revisor delegado — hecho (sin commit)

## Log
L1 (2026-12-26): el usuario autoriza implementar la idempotencia con los requisitos anteriores y pide revisión independiente del backend, la transacción, la migración y la concurrencia. Riesgo: ítems 1 (migración), 3 (contrato) y 4 (concurrencia).
L2: cambio frente a la propuesta: las pendientes no se eliminan (antes 7 días). La base impide borrarlas y la aplicación no tiene permiso DELETE; no se implementa limpieza automática.
L3 (2026-12-26): frontend 1161/1161 y build correcto. Backend `verify`: fallas previas idénticas con y sin el cambio (42 + 26, 68 pruebas); pruebas de agenda en verde. Mutación: sin el bloqueo fallan las dos pruebas de concurrencia. Revisión independiente: sin bloqueantes; 1 mayor (cancelada anunciada como guardada en respuesta tardía; RED y GREEN) y menores 1-5 atendidos (el 2 solo con texto y documentación). Navegador: 12 escenarios en M03-44..55.
