# F1 - Pacientes y agenda: propuesta de transición (NO aprobada; no implementar)

Fuente: `.github/docs/Sonrisa_Requerimientos_Funcionales_y_Flujos_v1.0.md` §15.1, RF-004 a RF-018, FL-01, FL-02, §8.1 y §8.3, CA-01..04, CA-16, CA-18, §11 y §16.1. Todo lo que no esté en la especificación se marca **[PENDIENTE]**: requiere decisión del consultorio o del odontólogo y no se asume.

## 1. Objetivo
"CRUD de pacientes, responsables, privacidad, servicios, agenda, estados, reprogramación y dashboard operativo." Condición de avance de la especificación: **flujos FL-01 y FL-02 con mensajes simulados y sin duplicados.** Todo con datos sintéticos.

## 2. Alcance
**Incluido**
- Servicios (RF-005): nombre, descripción, duración sugerida, precio de referencia, activo. Catálogo inicial §0.2 solo como nombres; sin precios ni duraciones inventados.
- Pacientes (RF-006): crear, consultar, actualizar, **desactivar** (nunca eliminar).
- Identificación única y duplicados (RF-007, CA-01): búsqueda por tipo y número de documento; advertencia de coincidencias; excepción justificada.
- Responsables/representantes (RF-008).
- Consentimiento de datos (RF-009) y preferencias de comunicación (RF-010) como registros separados con versión, fecha, canal, responsable y retiro.
- Agenda (RF-011..014): cita con paciente, servicio/motivo, fecha, hora, duración, observaciones **administrativas**; sin cruces para el único odontólogo (CA-03); ciclo de estados §8.1; reprogramación con historial y enlace entre citas (CA-04).
- Recordatorio (RF-015): generación y programación del evento (24 h por defecto, configurable) con **envío simulado**; una cita tiene un solo recordatorio vigente (§8.3).
- Check-in (RF-018, P1): llegada y hora de recepción.
- Dashboard operativo: citas de hoy, pendientes de confirmar.
- Configuración del consultorio (RF-004, completar): horario y zona horaria (por defecto `America/Bogota`, §8.3); pantalla de administración (en F0 solo existe la API).
- Auditoría (RF-045, CA-16): creación/edición de pacientes y citas, consultas sensibles, cambios de permisos.

**Excluido (fases posteriores o fuera de alcance)**
Historia clínica, anamnesis, odontograma, diagnóstico y evolución (F2, incluida la apertura del expediente del paso 6 de FL-01); tratamientos, documentos y firma (F3); WhatsApp real, webhook y respuestas RF-016/017 (F4); pagos y reportes financieros (F5); portal del paciente; exportación RF-047; retención RF-046 (se aplica a historia clínica); múltiples sedes u odontólogos; datos reales de pacientes.

## 3. Módulos
Servicios; Pacientes (+representantes, consentimientos de datos, preferencias); Agenda (+ eventos de cita); Recordatorios (puerto de mensajería con implementación simulada); Dashboard; ampliación de Configuración. Estructura por módulos `com.sonrisa.<modulo>` con `web/application/domain/persistence`, como F0.

## 4. Dependencias con F0
Autenticación, sesión, CSRF y roles; `@PreAuthorize` por permiso; auditoría; configuración del consultorio (zona horaria y horario); almacenamiento privado solo si se adjunta evidencia de consentimiento (RF-009). Condición recomendada: **B1-B4 cerrados** antes de empezar (decisión del usuario: cerrar F0 primero). El endurecimiento E1-E9 no bloquea el desarrollo sintético, pero sí cualquier dato real.

## 5. Permisos (propuesta; requiere confirmación)
Mínimo privilegio, validado en backend (RF-049/§4.1). Permisos nuevos a sembrar, p. ej.: `patient:read|create|update|deactivate`, `privacy:read|manage`, `service:read|manage`, `appointment:read|create|update|cancel|checkin`, `dashboard:read`.
- ADMIN: todo lo administrativo (§4).
- ASSISTANT (recepción): pacientes administrativos, agenda, check-in, comunicación; **sin** notas clínicas ni diagnósticos (no existen aún).
- DENTIST: **[PENDIENTE]** alcance exacto sobre agenda y pacientes (la especificación define su acceso clínico, no el administrativo).
Cada endpoint comprueba permiso; un auxiliar no debe alcanzar nada fuera de su perfil por API directa (CA-02).

## 6. Cambios previstos
**Backend:** módulos y endpoints REST de servicios, pacientes, representantes, consentimientos, preferencias, citas (crear, reprogramar, cancelar, transiciones, check-in), recordatorios simulados, dashboard; máquina de estados de cita; manejo transaccional y concurrente de disponibilidad; auditoría de lecturas sensibles de pacientes.
**Frontend:** búsqueda/listado y ficha de paciente (con advertencia de duplicados), formulario con representante y consentimientos, catálogo de servicios, agenda (día/semana) y formulario de cita, reprogramación, check-in, dashboard, pantalla de configuración del consultorio. Responsive a 360/390 px, tablet y escritorio (CA-18); accesibilidad de formularios.

## 7. Base de datos y migraciones previstas (numeración tentativa; V7 ya existe)
Cada migración concede de forma explícita los permisos DML mínimos al rol de ejecución (regla de V7).
- V8: `clinic` (zona horaria) y horario (`clinic_schedule` **[PENDIENTE: formato de horarios y excepciones]**); semilla de permisos nuevos.
- V9: `service` (sin precios sembrados).
- V10: `patient` (unicidad de tipo+número de documento con excepción justificada), `patient_representative`, `privacy_consent`, `communication_preference`.
- V11: `appointment` con restricción de exclusión GiST sobre `tstzrange` (sin extensión; un solo odontólogo), `appointment_event` (historial), `appointment_reminder` (único vigente por cita, idempotente).
Sin borrado físico de pacientes ni citas.

## 8. Riesgos de seguridad y privacidad
Datos personales y sensibles (§11.2): minimización de campos; no registrar PII en logs ni en `ProblemDetail`; auditoría de consultas sensibles; protección contra enumeración y fuerza bruta en la búsqueda de pacientes (límite de tasa); IDOR en todos los recursos por id; validación de entrada y XSS (el frontend no usa `innerHTML`); mensajes simulados **sin** información de salud (§8.3); consentimiento y finalidades con versión y evidencia; menores y representantes (RF-008, CA-13 se completa en F3); sincronización de zona horaria; concurrencia en reservas (dos peticiones simultáneas); **datos sintéticos únicamente** y entorno de pruebas separado; textos legales/de privacidad **no inventados**: los aprueba el odontólogo/asesoría jurídica **[PENDIENTE]**.

## 9. Pruebas
- **Unitarias:** máquina de estados de cita (transiciones válidas/ inválidas), reglas de solapamiento, normalización y detección de duplicados, caducidad/unicidad del recordatorio, permisos.
- **Integración (PostgreSQL real):** reserva concurrente de la misma franja (exactamente una gana), reprogramación atómica con historial y recordatorio anterior invalidado, idempotencia del recordatorio, restricción de unicidad de documento, auditoría.
- **API por roles:** cada endpoint con roles permitidos y no permitidos, IDOR, CSRF, acceso anónimo.
- **Frontend:** Vitest de componentes/servicios; comprobación manual a 360/390 px, tablet y escritorio.
- **Aceptación:** guion con datos sintéticos de FL-01 y FL-02 (mensajes simulados).

## 10. Criterios verificables para considerar F1 terminada
1. CA-01: buscar por documento encuentra al paciente existente y evita el duplicado accidental; la excepción exige justificación.
2. CA-03: una franja ocupada no se puede reservar, incluso con peticiones concurrentes (prueba de integración).
3. CA-04: al reprogramar se conserva el historial y se invalida el recordatorio anterior; solo hay un recordatorio vigente por cita.
4. CA-02 (alcance administrativo): un usuario sin permiso no accede a pacientes/agenda por API directa; pruebas por rol.
5. CA-16 (parcial): creación, edición, consulta sensible y cambios de permiso quedan auditados.
6. CA-18: registro de paciente, agenda y dashboard usables a 360, 390, tablet y escritorio.
7. FL-01 (pasos 1-5 y 7) y FL-02 (pasos 1-3, con 4-7 simulados) ejecutables de punta a punta con datos sintéticos.
8. Reglas §8.1 y §8.3 aplicadas: estados y transiciones, un recordatorio vigente, sin información de salud en mensajes, ausencia de respuesta no equivale a confirmación.
9. `clean verify` y `npm test`/`build` verdes; CI verde; migraciones aplicadas por el propietario del esquema.
10. Revisión independiente de seguridad sin bloqueantes; ningún dato real en repositorio, pruebas ni respaldos.

## 11. Decisiones que necesito del consultorio/odontólogo antes de diseñar (§16.1)
Horarios de consulta y excepciones; zona horaria; duración por servicio; política de tardanza, cancelación y no-show; tipos de documento aceptados y datos mínimos del paciente; reglas de duplicado y excepciones; finalidades y textos de consentimiento de datos y preferencias de comunicación (aprobados por el profesional); quién del consultorio puede ver qué en agenda/pacientes (alcance de DENTIST); responsable del tratamiento de datos.

## 12. Relación con la especificación v1.1 (borrador, extiende la v1.0)
La v1.1 no cambia el alcance de F1, pero lo condiciona: RF-001 a RF-050, FL-01 a FL-10 y CA-01 a CA-18 siguen vigentes. (a) RF-005 (servicios) se amplía con el módulo financiero (F5): el modelo de servicio debe poder extenderse sin precios inventados. (b) Los datos de RF-004 (profesional) y RF-006 (paciente: nombre completo, documento, fecha de nacimiento para reglas de menores RF-058/RF-071/RF-072) alimentan los documentos de F3: se diseñan completos desde F1. (c) RF-009 (consentimiento de datos) se mantiene **separado** de las autorizaciones por ítem (RF-074 a RF-076). (d) Las preguntas P-00..P-35 de la v1.1 siguen abiertas y no se resuelven aquí.
