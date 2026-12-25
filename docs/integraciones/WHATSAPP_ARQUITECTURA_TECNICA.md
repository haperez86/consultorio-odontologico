# Integración WhatsApp: propuesta de arquitectura técnica

Estado: propuesta (no implementada). Producto interno Sonrisa; marca visible: Salud & Estética Dental.
Fecha de investigación: 2026-12-16. Rama de referencia: `feat/documents-professional-link`.

Leyenda: **[VERIFICADO]** = comprobado en documentación oficial de Meta en la fecha indicada (ver sección 16). **[SUPUESTO]** = decisión de diseño o dato no comprobado; debe validarse antes de construir.

Requisitos funcionales de referencia (`.github/docs/Sonrisa_Requerimientos_Funcionales_y_Flujos_v1.0.md`): RF-009, RF-010, RF-015, RF-016, FL-02, CA-04, CA-05, CA-06, regla de negocio "una cita solo genera un recordatorio vigente" y "no se envía información de salud por WhatsApp"; sección 12 (Integración automática de WhatsApp) y fase F4.

---

## 0. Resumen ejecutivo

- Recomendación: **WhatsApp Business Platform Cloud API oficial, conexión directa** (sin BSP) como primera opción; BSP (p. ej. Twilio, 360dialog) como alternativa si el consultorio no quiere administrar token/webhook. Esto coincide con la sección 12 de la especificación ("Cloud API oficial o proveedor oficial autorizado").
- Diseño: módulo `messaging` independiente de `agenda`, con puerto `MessagingProvider`, adaptadores `WhatsAppCloudAdapter` y `SimulatedProvider`, y patrón **outbox** transaccional. Agenda solo publica "intenciones de mensaje"; nunca llama a Meta.
- Solo plantillas de categoría **Utility**, sin información clínica (fecha, hora, nombre del consultorio, enlace seguro).
- Prerrequisito no técnico y de mayor plazo: portfolio comercial de Meta, verificación del negocio, número de WhatsApp y plantillas aprobadas. **No se asume que el consultorio los tenga.**
- Hallazgo importante de precios: desde el 1 de octubre de 2026 los mensajes de utilidad enviados dentro de una ventana de servicio abierta **dejan de ser gratuitos**, y hay cambios de tarifas para Colombia el 1 de enero de 2027 (sección 12).

---

## 1. Alternativas de proveedores

| Opción | Descripción | Ventajas | Desventajas | Estado |
|---|---|---|---|---|
| A. Cloud API directa (recomendada) | Meta aloja la API; el backend de Sonrisa llama a Graph API y recibe webhooks. | Sin intermediario, sin recargo de BSP, control total de datos y logs; alineado con la especificación. | El consultorio (o su delegado) administra cuenta Meta, token, plantillas, calidad. Más trabajo técnico de operación. | [VERIFICADO] existe y es la API vigente. |
| B. BSP / Solution Partner (Twilio, 360dialog, etc.) | Proveedor oficial intermedia la API y suele ofrecer consola, soporte y facturación propia. | Onboarding asistido, soporte, a veces facturación local. | Costo adicional del BSP [SUPUESTO: varía por proveedor; no verificado], dependencia de un tercero, otro tratamiento de datos a evaluar. | [VERIFICADO] el modelo existe (Meta documenta Solution Partners/Tech Providers); precios de cada BSP no verificados. |
| C. On-Premises API | API autoalojada anterior. | — | **Descontinuada**: la documentación oficial indica fin de soporte el 23 de octubre de 2025; ya no envía mensajes. No es opción. | [VERIFICADO] (página "On-Premises API sunset" y su changelog). |
| D. Enlace `wa.me` (click-to-chat) manual | El recepcionista abre WhatsApp con texto prellenado. | Cero costo, cero onboarding. | No es automático, no hay estado de entrega, no hay webhook ni respuesta interactiva, no hay registro fiable, no cumple RF-015/RF-016 ni CA-05. | Solo **fallback** (la especificación sección 12 ya lo exige: "opción de abrir WhatsApp manual con texto preparado"). |
| E. Coexistencia con la app WhatsApp Business | Un número que ya usa la app WhatsApp Business se conecta a la API y se sigue usando en el teléfono. | Conserva el número y el historial de chats del consultorio. | Requiere flujo de Embedded Signup personalizado; las limitaciones detalladas están en una página específica que no se pudo consultar. | [VERIFICADO parcial] Meta documenta soporte para números de la app Business mediante Embedded Signup (convierte la cuenta existente en cuenta de mensajería). Limitaciones: **[SUPUESTO / pendiente de verificar]**. |

Decisión técnica: implementar A detrás del puerto `MessagingProvider`; si el consultorio opta por B, solo cambia el adaptador. Mantener D como alternativa manual en la UI.

Nota: Meta anunció el retiro de los mensajes de **marketing** por Cloud API (13 de octubre de 2027, hacia la Marketing Messages API) [VERIFICADO vía resultado de búsqueda del blog oficial de desarrolladores; no leído en detalle]. No afecta a este diseño porque solo se usan plantillas Utility.

---

## 2. Requisitos de Meta (prerrequisitos de activación)

Ninguno se asume cumplido. Checklist de activación:

1. **Portfolio comercial de Meta (Meta Business portfolio / Business Manager)** propiedad del consultorio. [SUPUESTO: no existe aún.]
2. **Verificación del negocio** (Business Verification). [VERIFICADO] Sube el límite inicial de mensajes iniciados por la empresa (ver sección 12/10). Documentos legales del consultorio requeridos; los criterios exactos no se verificaron.
3. **WhatsApp Business Account (WABA)** dentro del portfolio.
4. **Número de teléfono**: registrarlo en la plataforma, verificarlo por SMS/llamada y definir **nombre para mostrar (display name)**, sujeto a aprobación. [VERIFICADO] la documentación indica que el display name se muestra en lugar del número en el cliente. El número no puede estar registrado a la vez en otra API (ver coexistencia, sección 1).
5. **App de Meta (tipo Business)** con producto WhatsApp y los permisos de mensajería necesarios. [SUPUESTO: nombres exactos de permisos a confirmar al crear la app: `whatsapp_business_messaging`, `whatsapp_business_management`.]
6. **System User** del portfolio con **token de acceso de larga duración/permanente**, asignado al WABA. [SUPUESTO sobre el procedimiento exacto; es la práctica recomendada para integraciones de servidor.] Un token expirado produce error 190 [VERIFICADO].
7. **Método de pago** en la WABA (los mensajes se cobran por entrega; sin método de pago los envíos pueden detenerse) [VERIFICADO parcialmente: la doc de precios advierte que sin método de pago los mensajes de servicio pueden detenerse tras el nivel gratuito].
8. **Endpoint de webhook HTTPS** público con certificado válido, alcanzable por Meta (sección 7). Un entorno de desarrollo requiere túnel o dominio de pruebas.
9. **Plantillas** creadas y **aprobadas** (sección 8).
10. **Opt-in** documentado de cada paciente (sección 9). [VERIFICADO] Meta recomienda mensajear solo a usuarios que dieron opt-in, y esto afecta la calidad del número.

Cuenta de prueba: [SUPUESTO] Meta ofrece número de prueba/sandbox para desarrollo; confirmar al crear la app. La especificación (sección de pruebas) pide pruebas sandbox/test.

---

## 3. Arquitectura recomendada

### 3.1 Estado actual (código leído, sin modificar)

- `agenda/application/ReminderService`: `simulate`, `simulateAsSystem`, `dueAppointmentIds`. Hoy decide permiso con `PatientService.communicationAllowed(patientId, "WHATSAPP")`, marca `appointment_reminder` como `SENT_SIMULATED` o `BLOCKED`, guarda `message_preview`, cambia la cita `PROGRAMADA -> PENDIENTE_CONFIRMACION`, inserta `appointment_event` (`REMINDER_SIMULATED`) y audita (`AuditEventType.REMINDER_SIMULATED`).
- `ReminderSimulationJob`: `@Scheduled`, activo solo con `sonrisa.agenda.reminder-simulation-enabled=true`.
- `domain/Reminder`: estados `SCHEDULED`, `SENT_SIMULATED`, `BLOCKED`, `CANCELLED`.
- Tabla `appointment_reminder` (V11): un recordatorio vigente por cita (índice único parcial), índice de vencidos por `scheduled_for`.
- Paciente: `phone`, `secondaryPhone` en `Patient`; `privacy_consent` y `communication_preference` (V10) son tablas **append-only** con `channel` (`WHATSAPP/PHONE/EMAIL`) y `status` (`OPT_IN/OPT_OUT`), `source`, `recorded_by`, `recorded_at`. Ya existe la base de RF-009/RF-010.

### 3.2 Estructura propuesta

Nuevo paquete `com.sonrisa.messaging` (misma estructura `application / domain / persistence / web` que los demás módulos):

```
agenda  --(evento de dominio / llamada a MessagingFacade.enqueue)-->  messaging
messaging.application   OutboxDispatcher, MessageComposer, InboundProcessor, WebhookService
messaging.domain        OutboundMessage, MessageStatus, InboundEvent, Template
messaging.port          MessagingProvider  (interfaz)
messaging.provider      WhatsAppCloudAdapter, SimulatedProvider
messaging.persistence   repositorios JDBC
messaging.web           WhatsAppWebhookController, MessagingAdminController
```

Puerto (boceto):

```java
public interface MessagingProvider {
    SendResult send(OutboundRequest request);   // template + variables + destino E.164 + idempotencyKey
    String name();                               // "WHATSAPP_CLOUD" | "SIMULATED"
}
```

Reglas de independencia:

- `messaging` no importa clases de `agenda`. Agenda le pasa un DTO neutro (`MessageIntent`: tipo, `appointmentId` como referencia opaca, `patientId`, fecha/hora/nombre del consultorio ya formateados, plantilla lógica). El resultado de respuestas entrantes vuelve a agenda por un puerto inverso `AppointmentReplyHandler` implementado en `agenda` (confirmar/cancelar/solicitar cambio), de modo que las reglas de estado siguen siendo de agenda.
- Perfil `sonrisa.messaging.provider=simulated|whatsapp-cloud`. Por defecto `simulated` (dev y CI); producción exige `whatsapp-cloud` explícito.

### 3.3 Outbox

1. Agenda, **en la misma transacción** que crea/cancela/reprograma la cita, inserta una fila en `message_outbox` (estado `PENDING`, `dedupe_key` única).
2. `OutboxDispatcher` (job `@Scheduled`, `SELECT ... FOR UPDATE SKIP LOCKED`, lotes pequeños) toma filas `PENDING` con `next_attempt_at <= now()`, revalida reglas en el momento del envío (cita aún vigente y estado válido, opt-in vigente, plantilla activa, número de WhatsApp conectado), llama al puerto y registra el resultado.
3. Webhooks de estado actualizan `message_outbox` y `message_delivery_event`.
4. Un envío nunca ocurre dentro de la transacción de agenda (una caída de Meta no bloquea agendar).

### 3.4 Qué conservar y qué reemplazar del código actual

| Elemento actual | Decisión |
|---|---|
| `appointment_reminder` y su índice único (un recordatorio vigente por cita), `scheduled_for` | **Conservar**: sigue siendo el "plan de recordatorio" de la cita (cuándo debe salir). |
| `ReminderService.simulateInternal` | **Reemplazar** su cuerpo: en lugar de marcar `SENT_SIMULATED`, valida y **encola** en outbox; la transición a `PENDIENTE_CONFIRMACION` ocurre cuando llega `sent`/`delivered` (o al encolar, decisión del consultorio; ver sección 14). Mantener `simulate` como acción manual de prueba solo con proveedor simulado. |
| `communicationAllowed(patientId, "WHATSAPP")` | **Conservar y reutilizar** como compuerta de consentimiento. Ampliarla para exponer también `OPT_OUT` por mensaje entrante "STOP/Baja". |
| `ReminderSimulationJob` | **Reemplazar** por (a) un job que materializa recordatorios vencidos en outbox y (b) `OutboxDispatcher`. Conservar el flag como `sonrisa.messaging.enabled`. |
| `message_preview` / `Reminder.messagePreview` | **Conservar** como texto renderizado para el historial (sin datos clínicos). |
| `BLOCKED` + `blocked_reason` | **Conservar** (CA-06: sin consentimiento no se envía). |
| `AuditEventType.REMINDER_SIMULATED` | **Conservar** y añadir tipos nuevos (sección 9.6). |
| `AppointmentView` (recordatorio simulado en la vista) | Extender con estado de confirmación derivado (sección 15). |

---

## 4. Flujos funcionales

### A. Confirmación de citas (FL-02, RF-016, CA-05)

1. Se crea la cita (`PROGRAMADA`) -> agenda encola `APPOINTMENT_CREATED_NOTICE` (opcional, configurable) y programa el recordatorio.
2. Se envía la plantilla Utility con botones de respuesta rápida: Confirmar / Solicitar cambio / Cancelar [VERIFICADO el uso de plantillas con botones de respuesta rápida en la especificación y en el modelo de plantillas; límites exactos de botones por validar al crear la plantilla].
3. Respuesta entrante del paciente (webhook `messages`, tipo `button` o `interactive`): `InboundProcessor` la correlaciona con el mensaje saliente (por `context.id` del mensaje original [SUPUESTO: campo `context.message_id`/`context.id` en el payload; verificar contra payload real de prueba] o por el `payload` del botón que incluya un token opaco de la cita).
4. `AppointmentReplyHandler`:
   - Confirmar: cita -> `CONFIRMADA`, **una sola vez** (CA-05; idempotencia por `wa_message_id` único).
   - Cancelar: cita -> `CANCELADA` según reglas de agenda.
   - Solicitar cambio: no cambia la cita; crea una **tarea para recepción** (estado "cambio solicitado") y notifica en la UI.
5. Reglas (de la especificación): la respuesta no cambia una cita `COMPLETADA`/pasada ni sobrescribe una cancelación posterior; la ausencia de respuesta **no** confirma.
6. Texto libre del paciente (no botón): no se interpreta automáticamente; se guarda en bandeja y se alerta a recepción. Palabras de baja ("STOP", "Baja") **[SUPUESTO]**: registran `OPT_OUT` y se confirman manualmente según política de la clínica.

### B. Recordatorios configurables (RF-015)

- Antelación y frecuencia **configurables**, almacenadas en `messaging_setting` (sección 5); valor inicial propuesto por la especificación: 24 h antes. No se inventan otros valores: el consultorio decide (sección 14).
- Al crear/reprogramar la cita se calcula `scheduled_for = starts_at - lead_time`. Si ya pasó (cita muy próxima), se aplica la política configurada ("enviar ahora" o "omitir").
- Ventana de envío (horas permitidas, p. ej. no de madrugada): configurable [SUPUESTO: valor lo define el consultorio].
- Un solo recordatorio vigente por cita se mantiene (índice único actual); si el consultorio define varios recordatorios, hay que relajar esa restricción (decisión de negocio, sección 14).
- Compuertas previas al envío: opt-in WhatsApp vigente (`communicationAllowed`), teléfono válido E.164, plantilla aprobada, número conectado y calidad no en pausa.

### C. Cancelación y reprogramación (CA-04)

- Cancelar/reprogramar en agenda -> en la misma transacción: cancelar el recordatorio pendiente (`CANCELLED`, y marcar sus filas outbox `PENDING` como `CANCELLED`), y encolar el aviso correspondiente (plantilla `cita_cancelada` o `cita_reprogramada`) si hay opt-in.
- Reprogramar conserva el historial (CA-04) y genera nuevo recordatorio para la nueva fecha.
- Mensajes ya enviados no se "retiran" (WhatsApp no lo permite); por eso el aviso debe enviarse al cambiar y el flujo A debe validar siempre el estado actual de la cita al recibir una respuesta tardía.
- Cancelación iniciada por el paciente por WhatsApp sigue el flujo A.

### D. Registro de comunicaciones

- Toda salida y toda entrada queda en `message_outbox` / `message_inbound` y eventos de entrega en `message_delivery_event` (sección 5).
- El historial por cita y por paciente muestra: plantilla, texto renderizado, estado (`QUEUED/SENT/DELIVERED/READ/FAILED/BLOCKED/CANCELLED`), marca de tiempo de Meta, código de error y acción manual.
- Fallo del proveedor -> alerta en panel y opción **manual** `wa.me` con texto preparado (CA-06, sección 12 de la especificación).
- Conservación: el contenido no clínico se conserva según política del consultorio [SUPUESTO; definir periodo].

---

## 5. Modelo de datos propuesto

Siguiente migración: **V27 tentativa** (la última existente es `V26__finance_reports.sql`; verificar al crear la rama). Nombre propuesto: `V27__whatsapp_messaging.sql`. Estilo Flyway observado: tablas en singular y snake_case, `uuid PRIMARY KEY`, `varchar(n)` con `CHECK (... IN (...))`, `timestamptz NOT NULL DEFAULT now()`, `REFERENCES ... ON DELETE RESTRICT`, `seq bigint GENERATED ALWAYS AS IDENTITY UNIQUE` para orden, triggers `append_only_reject_change()` en tablas de historial, y `GRANT ... TO ${app_role}` con DML mínimo. Si se parte en varias entregas, usar V27, V28, ... según la sección 13.

```sql
-- Conexión WhatsApp (una por consultorio). Sin secretos: el token vive fuera de la BD (sección 9.1).
CREATE TABLE whatsapp_connection (
    id                   uuid         PRIMARY KEY,
    provider             varchar(20)  NOT NULL CHECK (provider IN ('WHATSAPP_CLOUD', 'SIMULATED')),
    waba_id              varchar(40),
    phone_number_id      varchar(40),
    display_phone        varchar(20),            -- E.164 informativo, verificado por el consultorio
    display_name         varchar(120),
    status               varchar(20)  NOT NULL CHECK (status IN ('NOT_CONFIGURED','PENDING','CONNECTED','PAUSED','ERROR')),
    quality_rating       varchar(10),            -- GREEN/YELLOW/RED/UNKNOWN según Meta
    messaging_limit      varchar(20),            -- p. ej. TIER_250
    last_checked_at      timestamptz,
    created_at           timestamptz  NOT NULL DEFAULT now(),
    updated_at           timestamptz  NOT NULL DEFAULT now()
);

-- Configuración (clave/valor tipada o columnas; propuesta: columnas explícitas)
CREATE TABLE messaging_setting (
    id                    uuid        PRIMARY KEY,
    reminders_enabled     boolean     NOT NULL DEFAULT false,
    reminder_lead_minutes integer     CHECK (reminder_lead_minutes > 0),   -- sin valor por defecto inventado
    send_window_start     time,
    send_window_end       time,
    notify_on_create      boolean     NOT NULL DEFAULT false,
    notify_on_cancel      boolean     NOT NULL DEFAULT false,
    notify_on_reschedule  boolean     NOT NULL DEFAULT false,
    updated_by            uuid        REFERENCES app_user (id),
    updated_at            timestamptz NOT NULL DEFAULT now()
);

-- Plantillas lógicas del consultorio, ligadas a la plantilla aprobada en Meta
CREATE TABLE message_template (
    id              uuid         PRIMARY KEY,
    code            varchar(40)  NOT NULL,        -- cita_recordatorio, cita_cancelada, ...
    meta_name       varchar(80)  NOT NULL,
    language        varchar(10)  NOT NULL,        -- es_CO / es
    category        varchar(15)  NOT NULL CHECK (category IN ('UTILITY','AUTHENTICATION','MARKETING')),
    approval_status varchar(15)  NOT NULL CHECK (approval_status IN ('DRAFT','PENDING','APPROVED','REJECTED','PAUSED','DISABLED')),
    body_preview    varchar(1024) NOT NULL,        -- texto con {{1}}, {{2}} para la UI
    variables       varchar(200)  NOT NULL,        -- nombres ordenados: nombre,fecha,hora,consultorio
    active          boolean      NOT NULL DEFAULT true,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    UNIQUE (code, language)
);

-- Outbox de salida + registro de comunicaciones
CREATE TABLE message_outbox (
    seq              bigint       GENERATED ALWAYS AS IDENTITY UNIQUE,
    id               uuid         PRIMARY KEY,
    kind             varchar(30)  NOT NULL CHECK (kind IN ('REMINDER','CREATED_NOTICE','CANCELLED_NOTICE','RESCHEDULED_NOTICE')),
    appointment_id   uuid         REFERENCES appointment (id) ON DELETE RESTRICT,
    patient_id       uuid         NOT NULL REFERENCES patient (id) ON DELETE RESTRICT,
    template_id      uuid         REFERENCES message_template (id),
    to_phone_enc     bytea,                       -- E.164 cifrado a nivel de aplicación (sección 9.2)
    to_phone_hash    varchar(64),                 -- HMAC para búsqueda/deduplicación sin descifrar
    to_phone_masked  varchar(20),                 -- +57 *** *** 6122 para UI
    rendered_text    varchar(1024),               -- solo datos de cita; sin información clínica
    status           varchar(15)  NOT NULL CHECK (status IN ('PENDING','SENDING','ACCEPTED','SENT','DELIVERED','READ','FAILED','BLOCKED','CANCELLED','DEAD')),
    blocked_reason   varchar(30),
    dedupe_key       varchar(120) NOT NULL UNIQUE, -- p. ej. REMINDER:{appointmentId}:{scheduledFor}
    provider         varchar(20),
    provider_message_id varchar(120) UNIQUE,       -- wamid.*
    attempts         integer      NOT NULL DEFAULT 0,
    next_attempt_at  timestamptz  NOT NULL DEFAULT now(),
    error_code       varchar(20),
    error_detail     varchar(300),                 -- sin PII
    scheduled_for    timestamptz  NOT NULL,
    sent_at          timestamptz,
    delivered_at     timestamptz,
    read_at          timestamptz,
    created_by       uuid         REFERENCES app_user (id),  -- null = sistema
    created_at       timestamptz  NOT NULL DEFAULT now(),
    updated_at       timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX message_outbox_due_idx ON message_outbox (next_attempt_at) WHERE status = 'PENDING';
CREATE INDEX message_outbox_appointment_idx ON message_outbox (appointment_id);

-- Eventos de estado de Meta (append-only)
CREATE TABLE message_delivery_event (
    seq            bigint       GENERATED ALWAYS AS IDENTITY UNIQUE,
    id             uuid         PRIMARY KEY,
    outbox_id      uuid         REFERENCES message_outbox (id),
    provider_message_id varchar(120) NOT NULL,
    status         varchar(15)  NOT NULL,          -- sent/delivered/read/failed
    event_at       timestamptz  NOT NULL,          -- timestamp de Meta
    error_code     varchar(20),
    received_at    timestamptz  NOT NULL DEFAULT now(),
    UNIQUE (provider_message_id, status)           -- idempotencia de reintentos de Meta
);

-- Mensajes/respuestas entrantes (append-only)
CREATE TABLE message_inbound (
    seq              bigint       GENERATED ALWAYS AS IDENTITY UNIQUE,
    id               uuid         PRIMARY KEY,
    provider_message_id varchar(120) NOT NULL UNIQUE,   -- idempotencia
    in_reply_to_outbox_id uuid    REFERENCES message_outbox (id),
    patient_id       uuid         REFERENCES patient (id),
    from_phone_hash  varchar(64),
    type             varchar(20)  NOT NULL,        -- button/interactive/text/other
    interpreted      varchar(20)  CHECK (interpreted IN ('CONFIRM','CANCEL','CHANGE_REQUEST','OPT_OUT','OTHER')),
    text_excerpt     varchar(200),                 -- solo texto libre acotado; opcional según política
    event_at         timestamptz  NOT NULL,
    processed_at     timestamptz,
    result           varchar(30),                  -- APPLIED/IGNORED_STALE/IGNORED_DUPLICATE/NEEDS_REVIEW
    received_at      timestamptz  NOT NULL DEFAULT now()
);

-- Webhook crudo mínimo para depuración y reproceso (sin cuerpos de texto libre prolongados)
CREATE TABLE webhook_receipt (
    id             uuid         PRIMARY KEY,
    payload_hash   varchar(64)  NOT NULL UNIQUE,
    signature_ok   boolean      NOT NULL,
    received_at    timestamptz  NOT NULL DEFAULT now(),
    processed_at   timestamptz
);
```

Triggers `append_only_reject_change()` y `no_truncate` en `message_delivery_event`, `message_inbound` (la columna `processed_at/result` se actualiza vía tabla auxiliar o se excluye el UPDATE de esas dos columnas; decisión de implementación) y `webhook_receipt` si se desea inmutabilidad. `GRANT SELECT, INSERT, UPDATE` en `message_outbox`, `whatsapp_connection`, `messaging_setting`, `message_template`; `SELECT, INSERT` en las demás.

Ajustes a tablas existentes (migraciones separadas):

- `appointment_reminder`: añadir `outbox_id uuid` y ampliar el `CHECK` de `status` (`QUEUED`, `SENT`, `FAILED`) manteniendo `SENT_SIMULATED` para compatibilidad histórica. Es un cambio de formato persistido de la tabla: tratar como cambio de contrato y probar migración sobre datos existentes.
- `appointment_event.type`: añadir `REMINDER_SENT`, `CONFIRMED_BY_PATIENT_REPLY`, `CHANGE_REQUESTED` (hoy el `CHECK` incluye `REMINDER_SIMULATED`).
- Teléfono del paciente: hoy es texto plano en `patient`. Ver sección 9.2 antes de decidir si se cifra a nivel de columna (cambio de datos existentes = riesgo alto).
- BSUID: [VERIFICADO] Meta documenta identificadores de usuario por empresa (BSUID) y que `wa_id`/`from` pueden omitirse si el usuario adopta nombre de usuario. Para no depender solo del teléfono, añadir `provider_user_id varchar(80)` en `message_inbound` y preverlo como vínculo adicional al paciente.

---

## 6. Endpoints necesarios (REST)

Convención de permisos observada: `modulo:accion` (`appointment:read`, `appointment:write`, `clinic:update`, `audit:read`, `finance:report:read`, ...). Proponer permisos nuevos en la migración de roles (patrón de `V4__seed_roles_permissions.sql`):

| Permiso | Uso |
|---|---|
| `messaging:read` | Ver historial, estado de conexión, plantillas. |
| `messaging:send` | Reenviar/enviar manual, reintentar un fallido. |
| `messaging:config` | Configuración, plantillas, conexión (administrador del consultorio, según matriz de roles sección 5 de la especificación: "conexión WhatsApp"). |

| Método y ruta | Permiso | Descripción |
|---|---|---|
| `GET /api/messaging/connection` | `messaging:read` | Estado, calidad, límite, último chequeo (sin token). |
| `PUT /api/messaging/connection` | `messaging:config` | Guarda `waba_id`, `phone_number_id`, nombre; **nunca recibe el token** (va por entorno/secret store). |
| `POST /api/messaging/connection/test` | `messaging:config` | Verifica conexión contra Graph API (consulta del número) sin enviar mensajes a pacientes. |
| `GET/PUT /api/messaging/settings` | `messaging:read` / `messaging:config` | Antelación, ventana horaria, avisos activos. |
| `GET /api/messaging/templates` | `messaging:read` | Lista plantillas locales y su estado de aprobación. |
| `PUT /api/messaging/templates/{id}` | `messaging:config` | Asocia plantilla aprobada (nombre/idioma) y activa/desactiva. |
| `POST /api/messaging/templates/sync` | `messaging:config` | Sincroniza estado de aprobación desde Meta. |
| `GET /api/messaging/messages?patientId=&appointmentId=&status=&from=&to=` | `messaging:read` | Historial paginado; teléfono enmascarado. |
| `POST /api/messaging/messages/{id}/retry` | `messaging:send` | Reintenta un `FAILED`/`DEAD` (nueva `dedupe_key` de intento manual, auditado). |
| `GET /api/appointments/{id}/communications` | `appointment:read` + `messaging:read` | Historial de la cita y estado de confirmación. |
| `POST /api/appointments/{id}/reminder/send` | `appointment:write` + `messaging:send` | Reemplaza gradualmente `simulate`; encola ahora. |
| `POST /api/appointments/{id}/confirmation/manual` | `appointment:write` | Confirmación manual por recepción (tras llamada), distinta de respuesta WhatsApp. |
| `GET /webhooks/whatsapp` | público (verificación) | Handshake (sección 7). |
| `POST /webhooks/whatsapp` | público + firma | Recepción de eventos (sección 7). |

Los endpoints de webhook están fuera de la autenticación de usuario pero **no** son abiertos: se protegen con token de verificación y validación HMAC. Verificar la configuración actual de Spring Security para exponer solo estas dos rutas y exigir TLS.

---

## 7. Webhooks

[VERIFICADO] (documentación oficial "Create a webhook endpoint" y "Set up webhooks"):

- **Handshake GET**: Meta envía `hub.mode=subscribe`, `hub.challenge` (aleatorio) y `hub.verify_token`. Si el token coincide con el configurado, responder **HTTP 200 con el valor de `hub.challenge`**; si no, respuesta no-200 (preferible 4xx). Meta solo comienza a enviar eventos tras un 200 válido.
- **Firma POST**: cabecera `X-Hub-Signature-256: sha256=<hash>`. Calcular HMAC-SHA256 del **cuerpo crudo** con el *app secret*; comparar en tiempo constante; si no coincide, 4xx y no procesar. Implementación: leer el cuerpo como bytes antes de deserializar (no re-serializar JSON).
- **mTLS**: soportado opcionalmente; no se puede activar por número, solo por app [VERIFICADO]. Opcional, según infraestructura.
- **Reintentos**: si no responde 200, Meta reintenta con frecuencia decreciente hasta **7 días** o hasta éxito; puede haber duplicados -> el handler debe ser idempotente. Payload hasta 3 MB [VERIFICADO].
- **Forma del payload**: `object = whatsapp_business_account`; `entry[].changes[].value` con `field = messages`; dentro, `metadata` (display_phone_number, phone_number_id), `contacts[]` (perfil, `wa_id`, `user_id`) y `messages[]` (`from`, `id`, `timestamp` Unix, `type`, contenido) [VERIFICADO]. Los **estados** llegan por el mismo campo `messages` en `statuses[]`; la estructura exacta (`id`, `status`, `timestamp`, `recipient_id`, `errors[]`, `pricing`...) **no se verificó** en la página consultada: confirmar contra la referencia de "status messages" y un payload real de prueba. Esto es [SUPUESTO] hasta entonces.

Diseño del procesamiento:

1. Controlador: valida firma sobre bytes crudos -> guarda `webhook_receipt` (hash del payload) -> **responde 200 rápido** y procesa de forma asíncrona (o transacción corta). Los fallos transitorios internos responden 5xx para provocar reintento de Meta.
2. **Idempotencia**: `message_inbound.provider_message_id` único; `message_delivery_event (provider_message_id, status)` único; `webhook_receipt.payload_hash` único. La confirmación de cita se aplica una sola vez (CA-05) porque la transición `PENDIENTE_CONFIRMACION -> CONFIRMADA` se hace bajo bloqueo de la cita (`appointments.lock(id)` ya existe) y solo si el estado actual lo permite.
3. **Estados fuera de orden** [VERIFICADO]: progresión `sent -> delivered -> read`; conservar el estado más avanzado por mensaje; un `sent` tardío no revierte `delivered`/`failed`; `failed` no se reemplaza por `sent` tardío. Usar el `timestamp` del evento (resolución de 1 s), no la hora de recepción.
4. **Respuestas entrantes**: correlación con mensaje saliente, reglas del flujo A, nunca cambiar citas completadas, nunca sobrescribir cancelaciones posteriores.
5. **Alertas de cuenta** (`account_alerts`, cambios de calidad/límite, estado de plantillas): [VERIFICADO] Meta documenta el webhook `account_alerts` para denegación de escalado de límites; suscribirse también a eventos de actualización de plantilla y calidad de número [SUPUESTO: nombres de campos a verificar al suscribir] y reflejarlos en `whatsapp_connection`/`message_template`.
6. Seguridad: no registrar el cuerpo completo en logs (contiene teléfonos); rate limiting por IP en el endpoint; el `verify_token` es un secreto distinto del token de acceso.

---

## 8. Plantillas de mensajes

Categorías de Meta [VERIFICADO]: **Marketing**, **Utility**, **Authentication** (iniciadas por la empresa, enviables en cualquier momento con plantilla aprobada); los mensajes no plantilla ("service") solo dentro de la ventana de 24 h. Sonrisa usa **solo Utility**. Meta puede reclasificar una plantilla; si se reclasifica como Marketing cambia el costo y los límites [SUPUESTO sobre el proceso exacto; los criterios de categoría de utilidad no pudieron leerse de la página oficial consultada, validar en WhatsApp Manager antes de enviar]. Evitar lenguaje promocional.

Reglas de contenido propias (especificación, sección 12 y reglas de negocio): sin diagnósticos, tratamientos, servicios clínicos, resultados, fotografías ni datos clínicos; solo fecha, hora, nombre del consultorio y enlace seguro/protegido.

Variables sugeridas: `{{1}}` nombre (solo primer nombre), `{{2}}` fecha, `{{3}}` hora, `{{4}}` nombre del consultorio. No usar: profesional tratante si implica especialidad, nombre del procedimiento, motivo de consulta.

Ejemplos (texto sujeto a aprobación del consultorio y de Meta; idioma `es`; **[PENDIENTE] aprobación del consultorio**):

1. `cita_recordatorio` (Utility, botones: Confirmar / Solicitar cambio / Cancelar):
   "Hola {{1}}, le recordamos su cita en {{4}} el {{2}} a las {{3}}. Por favor confirme su asistencia con una de las opciones."
2. `cita_creada` (Utility):
   "Hola {{1}}, su cita en {{4}} quedó programada para el {{2}} a las {{3}}."
3. `cita_cancelada` (Utility):
   "Hola {{1}}, su cita en {{4}} del {{2}} a las {{3}} fue cancelada. Para una nueva fecha, comuníquese con el consultorio."
4. `cita_reprogramada` (Utility):
   "Hola {{1}}, su cita en {{4}} fue reprogramada para el {{2}} a las {{3}}."
5. `cita_enlace_seguro` (Utility, botón URL con parte dinámica): "Hola {{1}}, puede consultar los datos de su cita en {{4}} con este enlace personal." El enlace apunta al portal del paciente (enlace privado, sección 3 de la especificación) y **no** muestra información clínica en el mensaje.

Notas: el texto actual de `ReminderService.preview` ("Hola X, le recordamos su cita en {clinica} el {fecha} a las {hora}. Responda a este mensaje para confirmarla.") es coherente con la plantilla 1; la variante final depende de si se usan botones. Las plantillas deben aprobarse por el consultorio antes de enviarlas a Meta. Los límites de longitud, número de botones y variables [SUPUESTO] se validan en WhatsApp Manager.

---

## 9. Seguridad y privacidad

Contexto: el consultorio parece estar en Colombia (+57). Marco general a considerar con apoyo profesional: **Ley 1581 de 2012** (protección de datos personales / habeas data) y sus decretos reglamentarios. **Este documento no declara cumplimiento legal ni sanitario; debe validarlo un profesional** (consistente con la sección 11 de la especificación).

1. **Credenciales**: token de system user y *app secret* y `verify_token` solo en variables de entorno o gestor de secretos del servidor (p. ej. `SONRISA_WHATSAPP_ACCESS_TOKEN`, `SONRISA_WHATSAPP_APP_SECRET`, `SONRISA_WHATSAPP_VERIFY_TOKEN`) leídas por Spring `@ConfigurationProperties`. **Nunca** en Angular, en la BD, en el repositorio ni en logs. Rotación periódica; tokens con el mínimo de permisos. La API de configuración nunca devuelve el token (solo "configurado/no configurado").
2. **Teléfono**: normalizar a E.164 (`+57XXXXXXXXXX`); en `message_outbox` guardar cifrado a nivel de aplicación (clave en secret store) + hash HMAC para deduplicar + versión enmascarada para la UI. El teléfono del paciente hoy está en texto plano en `patient`; cifrarlo es una decisión separada de riesgo alto (migración de datos existentes) -> evaluar con el consultorio, no incluir en la primera entrega.
3. **Consentimiento y preferencias**: reutilizar `communication_preference` (RF-010, append-only, `OPT_IN/OPT_OUT`, fuente, responsable, fecha) y `privacy_consent` (RF-009). Regla dura: **sin `OPT_IN` vigente para `WHATSAPP`, no se envía** (CA-06); el `OPT_OUT` más reciente prevalece. Un `STOP`/baja recibido por WhatsApp registra `OPT_OUT` con `source = WHATSAPP`. El texto exacto de la autorización lo define el consultorio/asesor legal (sección 14).
4. **Minimización**: solo nombre (primer nombre), fecha, hora, consultorio y enlace; ningún dato clínico ni de servicio. `rendered_text` guarda únicamente eso. No guardar el contenido de textos libres del paciente más allá de un extracto acotado y solo si la política lo permite.
5. **Menores / representantes**: si el paciente es menor, el destinatario podría ser el representante; definir regla de a quién se escribe y de quién es el consentimiento [SUPUESTO: pendiente de decisión del consultorio].
6. **Auditoría**: reutilizar `AuditService`/`AuditEventType`. Tipos nuevos propuestos: `MESSAGE_SENT`, `MESSAGE_FAILED`, `MESSAGE_RECEIVED_REPLY`, `APPOINTMENT_CONFIRMED_BY_REPLY`, `MESSAGING_CONFIG_CHANGED`, `MESSAGING_RETRY_MANUAL`, `WEBHOOK_SIGNATURE_REJECTED`. Los metadatos de auditoría no incluyen teléfono completo ni texto libre.
7. **Webhook**: HTTPS, firma HMAC obligatoria, token de verificación, límite de tasa, sin logs de cuerpo. Autorización real en backend; la UI oculta controles pero no es la seguridad.
8. **Retención y derechos del titular** (consulta, actualización, supresión de contactos): definir con asesoría; el historial de comunicaciones es append-only, por lo que la política de retención/anonimización de teléfonos debe definirse antes de producción.
9. **Encargado de datos**: Meta (y el BSP, si aplica) tratan datos personales; revisar términos y eventuales transferencias internacionales con el asesor legal.

---

## 10. Manejo de errores

Categorías sobre códigos documentados [VERIFICADO, página oficial de códigos de error]:

| Categoría | Códigos | Acción del sistema |
|---|---|---|
| Límite/caudal (transitorio) | 130429 (throughput), 80007 (límite de tasa de la WABA), 131056 (demasiados mensajes al mismo destinatario) | Reintento con backoff exponencial + jitter; pausar el lote; 131056 solo espera para ese destinatario. |
| Destinatario no alcanzable (permanente) | 131026 (no está en WhatsApp/no aceptó términos/cliente desactualizado) | `FAILED` sin reintento; alerta; ofrecer llamada o `wa.me`. |
| Ventana de 24 h | 131047 | Usar plantilla (no enviar texto libre fuera de ventana). Bug de diseño si ocurre con plantilla. |
| Calidad/ecosistema | 131048 (número restringido por spam), 131049 (mensaje retenido para proteger el ecosistema; reintentar no garantiza entrega; esperar ≥24 h) | Pausar envíos del número, revisar calidad en WhatsApp Manager, alerta crítica. |
| Plantilla | 132000 (nº de parámetros), 132001 (no aprobada/nombre o idioma incorrecto), 132005, 132007 (viola política), 132012 (formato de parámetro), 132015 (pausada por baja calidad), 132016 (desactivada) | No reintentar; marcar plantilla `PAUSED`/`DISABLED`; alerta a administrador. Son errores de configuración. |
| Registro/credencial | 133010 (número no registrado), 190 (token expirado/ inválido) | Estado de conexión `ERROR`, detener el despacho y alertar a administrador; no reintentar a ciegas. |
| Otros / desconocido | cualquier otro | Reintentos limitados; luego dead-letter. |

Estrategia:

- **Reintentos**: máximo configurable (propuesta: 5 intentos) con backoff exponencial y jitter solo para errores transitorios y 5xx/timeouts de Graph API; `attempts`, `next_attempt_at` en outbox [SUPUESTO: números concretos a calibrar].
- **Dead-letter**: estado `DEAD` en `message_outbox` tras agotar intentos o error permanente; visible en el panel de errores con acción manual (reintentar / `wa.me` / marcar atendido), auditada. Cumple CA-06 (alerta y opción manual).
- **Idempotencia de envío**: `dedupe_key` única (tipo + cita + instante programado) evita duplicados ante reinicios o doble job. Ante timeout de la llamada a Meta (resultado desconocido) no reenviar a ciegas: dejar `SENDING` con marca, reconciliar con webhooks `sent` por `provider_message_id`/tiempo; si no aparece, reintento controlado y registro del posible duplicado. [SUPUESTO: Cloud API no ofrece clave de idempotencia verificada en la documentación consultada, por eso se reconcilia.]
  - **Implementado (2026-12-25):** un mensaje que queda en `SENDING` más de 10 minutos con el proveedor de Meta pasa a `FAILED` con `OUTCOME_UNKNOWN`; solo se reenvía a mano y con confirmación explícita. Con el proveedor simulado vuelve a la cola. Al reservar el mensaje se guardan el proveedor que realmente lo envía y la hora real. La respuesta del proveedor solo se registra si el mensaje sigue en envío o con resultado incierto.
- **Aislamiento de la agenda (2026-12-25):** los avisos se encolan en la transacción de la cita, cada paso dentro de un punto de guardado (`PROPAGATION_NESTED`). Un error de mensajería deshace solo ese paso; la cita se guarda. Requiere `JdbcTransactionManager` (`shared/config/TransactionConfig`): el gestor de JPA no permite continuar la transacción externa. El proyecto no tiene entidades JPA; si se incorporan, esta decisión debe revisarse.
- **Calidad y pausa**: monitorear calidad del número (señales: bloqueos, reportes, silenciados, archivados, últimos 7 días [VERIFICADO]) y límite de mensajería; si cae o llega alerta, pausar automáticamente (`PAUSED`) y notificar. Límite inicial de portfolio **250** contactos únicos fuera de ventana por 24 h, escalable a 2.000 (verificación de negocio o 2.000 envíos de alta calidad en 30 días), luego 10.000, 100.000 e ilimitado [VERIFICADO]. Un consultorio pequeño probablemente no supera 250, pero hay que confirmar volumen diario [SUPUESTO].
- **Throughput**: el valor por defecto de mensajes por segundo no pudo verificarse en las páginas leídas; usar despacho secuencial con límite configurable.

---

## 11. Configuración requerida

Backend (propiedades/variables de entorno; sin valores reales en el repositorio):

```
sonrisa.messaging.provider=simulated | whatsapp-cloud
sonrisa.messaging.enabled=false
sonrisa.messaging.dispatch-interval=PT30S
sonrisa.messaging.max-attempts=5
sonrisa.messaging.graph-api-version=<versión vigente>   # confirmar al implementar
SONRISA_WHATSAPP_ACCESS_TOKEN=<secret store>
SONRISA_WHATSAPP_APP_SECRET=<secret store>
SONRISA_WHATSAPP_VERIFY_TOKEN=<secret store>
SONRISA_WHATSAPP_PHONE_NUMBER_ID=<no secreto pero por entorno>
SONRISA_WHATSAPP_WABA_ID=<no secreto>
```

Infraestructura: dominio con HTTPS público para `/webhooks/whatsapp`; reloj/zona horaria del consultorio (ya existe `clinic.zone()`); job único (un solo nodo despacha o `SKIP LOCKED`); monitoreo y alertas de la cola outbox (profundidad, `DEAD`, edad del más antiguo).

Datos del consultorio: ver sección 14.

Frontend: sin secretos; solo consume los endpoints de la sección 6.

---

## 12. Costos y dependencias

Fuente: página oficial "WhatsApp Business Platform pricing" (developers.facebook.com/docs/whatsapp/pricing), consultada el 2026-12-16. La página no muestra fecha de publicación; su cambio fechado más reciente es el 1 de octubre de 2026 y lista cambios futuros al 1 de enero de 2027. **Verificar la versión vigente antes de decidir.**

[VERIFICADO]:

- **Modelo**: cobro **por mensaje entregado**, según categoría y país del destinatario (código de país). Reemplazó el modelo de conversaciones el **1 de julio de 2025**. Mensajes del usuario a la empresa no se cobran. Solo se cobran los entregados.
- **Categorías de plantilla**: Marketing, Utility, Authentication (cada una con tarifa propia). Mensajes sin plantilla ("service"): respuestas dentro de la ventana de 24 h.
- **Ventana de atención al cliente de 24 h**: se abre cuando el usuario escribe (o llama) y se reinicia con cada mensaje nuevo del usuario; sin ventana abierta solo se pueden enviar plantillas. Para recordatorios (iniciados por la clínica) normalmente no habrá ventana abierta, por lo que se enviarán como plantilla Utility.
- **Utility dentro de ventana abierta**: gratuitos desde el 1 de julio de 2025; **desde el 1 de octubre de 2026 se cobran a tarifa publicada**.
- **Mensajes de servicio**: 1.000 gratuitos al mes por número, sin acumulación; **desde el 1 de octubre de 2026 los que excedan ese nivel se cobran**; sin método de pago los mensajes de servicio pueden detenerse tras el nivel gratuito. Excepción para entidades gubernamentales/sin ánimo de lucro elegibles hasta el 31 de diciembre de 2027 (no aplica a un consultorio privado).
- **Ventana de punto de entrada gratuito**: chats iniciados desde anuncios Click to WhatsApp abren una ventana gratuita de hasta 7 días. Poco relevante para recordatorios.
- **Cambios próximos**: el **1 de enero de 2027** hay cambios de tarifas para USD, INR, IDR y **Colombia**.
- Las plantillas Utility enviadas **fuera** de ventana (caso normal de un recordatorio) se cobran por mensaje entregado según la tarifa de Colombia [VERIFICADO en términos generales del modelo; **la cifra no se verificó**].

**No verificado / no se inventan cifras**: la tarifa por mensaje Utility para Colombia (COP o USD), tarifas de BSP y recargos, costo de ventana de servicio posterior al 1/10/2026 en cifras concretas, costo mensual por número. El consultorio debe consultar la tarifa vigente en WhatsApp Manager / la tarjeta de tarifas oficial y estimar: citas/mes x recordatorios por cita (+ avisos de cancelación). 

Dependencias: cuenta Meta verificada, método de pago, número dedicado, aprobación de plantillas, dominio HTTPS, servicio de secretos, y (opcional) BSP.

---

## 13. Plan de implementación por fases

Cada fase es una entrega pequeña, con pruebas y sin enviar mensajes reales hasta la fase 5.

| Fase | Entregable | Criterios de aceptación | Pruebas |
|---|---|---|---|
| 0. Onboarding (no técnico, en paralelo) | Checklist de la sección 2 completo; número verificado; plantillas enviadas a aprobación. | Plantillas `APPROVED` en WhatsApp Manager; verificación de negocio solicitada. | Revisión manual. |
| 1. Puerto, outbox y proveedor simulado | Paquete `messaging`, migración `V27` (tentativa), `MessagingProvider`, `SimulatedProvider`, `OutboxDispatcher`, permisos `messaging:*`. `ReminderService` encola en vez de marcar simulado. | Reproduce el comportamiento actual (CA-06: sin opt-in -> `BLOCKED`); un recordatorio vigente por cita; cancelar/reprogramar cancela el pendiente (CA-04). | Unitarias del dispatcher (reintentos, `SKIP LOCKED`), integración con PostgreSQL de pruebas (Flyway), prueba de migración sobre datos de V11, pruebas de permisos. |
| 2. Configuración y UI administrativa | Endpoints `connection/settings/templates`, pantallas de la sección 15 (modo simulado). | Administrador configura antelación sin valores inventados; sin token en respuestas. | Pruebas de matriz de roles (como `0ee3bd1`), pruebas de componentes Angular, a11y. |
| 3. Webhook | `GET/POST /webhooks/whatsapp`, firma HMAC, idempotencia, estados fuera de orden. | Firma inválida -> 4xx; handshake correcto; evento duplicado no duplica efectos (CA-05); `failed` no se revierte. | Pruebas con payloads de ejemplo oficiales/sandbox, duplicados, orden invertido, cuerpo > tamaño esperado. |
| 4. Respuestas y confirmación | `InboundProcessor`, `AppointmentReplyHandler`, baja (`OPT_OUT`), tarea "solicitar cambio". | Confirmar aplica una sola vez; no cambia citas completadas ni cancelaciones posteriores; sin respuesta no confirma. | Pruebas de transiciones de estado, concurrencia con bloqueo de cita, replays. |
| 5. Adaptador Cloud API real (entorno de prueba) | `WhatsAppCloudAdapter`, mapeo de errores (sección 10), sincronización de plantillas/calidad. | Envío a número de prueba autorizado; estados `sent/delivered/read` reflejados; errores clasificados. | Pruebas contra sandbox/número de prueba, con un servidor HTTP simulado (WireMock o equivalente) en CI; sin llamadas reales en CI. |
| 6. Operación y producción controlada | Alertas, panel de errores, `wa.me` de respaldo, runbook, piloto con pacientes con opt-in documentado. | CA-05 y CA-06 verificados con envíos reales controlados; monitoreo de calidad activo. | Prueba E2E piloto; checklist de seguridad; revisión legal del texto de consentimiento. |

Estimación de tamaño (referencia, no compromiso): fases 1 y 3 son las mayores; aplicar la heurística de ~400 líneas por unidad de trabajo del proyecto.

---

## 14. Decisiones que debe confirmar el consultorio

1. **Número de WhatsApp**: la especificación (línea 25) indica que el teléfono **310 477 6122** aparece en una pieza y debe verificarse antes de configurar. Confirmar si es el número a usar, si ya está en la app WhatsApp Business (afecta coexistencia) y quién tiene acceso a recibir el código de verificación.
2. **Propietario de la verificación comercial y del portfolio Meta**: quién (razón social, NIT, representante legal) administra la cuenta y recibe notificaciones de Meta; quién aprueba plantillas.
3. **Antelación y frecuencia de recordatorios**: **configurables, sin valor inventado**. La especificación propone 24 h como valor inicial (RF-015); definir si se usan uno o varios recordatorios, ventana horaria de envío y qué hacer con citas muy próximas.
4. **Redacción del consentimiento** para comunicaciones por WhatsApp y su canal de captura (presencial, formulario, portal): debe revisarla un profesional legal; definir el mecanismo de baja.
5. **Avisos opcionales**: ¿aviso al crear cita?, ¿aviso de cancelación/reprogramación?, ¿enlace al portal?
6. **Momento de pasar a `PENDIENTE_CONFIRMACION`**: al encolar, al aceptar Meta o al entregar.
7. **BSP o directo**: ¿el consultorio asumirá la administración técnica (token, calidad) o prefiere un proveedor?
8. **Presupuesto y método de pago** para mensajes; volumen mensual estimado.
9. **Menores y representantes**: ¿a quién se escribe?
10. **Retención y supresión** de historial de mensajes y teléfonos.
11. **Textos finales de plantillas** (sección 8) y nombre visible del consultorio (display name).

---

## 15. Propuesta de pantallas (nivel wireframe, descripción en texto)

Sistema visual existente: negro, dorado y blanco, tipografía Inter, tokens `--sn-*`, mobile first, estados vacío/carga/error y accesibilidad (consistente con las skills `disenador-ui-ux` y `odontologia-ui-ux`). Ubicación sugerida: nueva sección "WhatsApp" dentro de Administración, visible con `messaging:read`/`messaging:config`.

1. **Configuración de WhatsApp** (`messaging:config`): tarjeta con proveedor (Simulado / Cloud API), campos WABA ID, Phone Number ID, nombre visible; aviso fijo "El token se configura en el servidor, no aquí"; botón "Probar conexión"; antelación del recordatorio (campo numérico + unidad), ventana horaria, interruptores de avisos. Móvil: una columna, botones de ancho completo.
2. **Estado de conexión**: banda superior con estado (Conectado/Pendiente/Pausado/Error) usando insignia de color + texto + icono (no solo color), calidad del número, límite de mensajería, último chequeo; lista de acciones recomendadas si hay error (p. ej. "token expirado").
3. **Plantillas**: tabla/tarjetas con código, categoría, estado de aprobación, vista previa con variables resaltadas, botón "Sincronizar estado"; advertencia visible "Sin datos clínicos" y bloqueo de edición del texto aprobado.
4. **Preferencias de notificación**: por tipo de aviso (recordatorio, creación, cancelación, reprogramación) activar/desactivar; y, en la ficha del paciente, bloque de preferencia de comunicación (WhatsApp OPT_IN/OPT_OUT, fecha, fuente, responsable) reutilizando RF-010.
5. **Historial de mensajes**: filtros (paciente, cita, estado, fecha); lista con teléfono enmascarado, plantilla, estado con línea de tiempo (Enviado -> Entregado -> Leído / Fallido + código), acción "Reintentar" o "Abrir WhatsApp manual" para fallidos. Móvil: tarjetas apiladas.
6. **Estado de confirmación de citas**: en agenda y detalle de cita, insignia de confirmación (Sin enviar / Enviado / Entregado / Confirmada por paciente / Cambio solicitado / Cancelada por paciente / Falló envío) con hora del evento y botón de confirmación manual; panel "Requiere atención" (fallos, cambios solicitados, textos libres) para recepción.

---

## 16. Fuentes

Consultadas el **2026-12-16** (acceso mediante herramienta de lectura web; contenido interpretado por resumen automático, por lo que las cifras y nombres deben contrastarse en la fuente original antes de implementar):

- https://developers.facebook.com/docs/whatsapp/pricing — modelo de precios, ventana de 24 h, cambios 1/jul/2025, 1/oct/2026 y 1/ene/2027.
- https://developers.facebook.com/docs/whatsapp/cloud-api/guides/set-up-webhooks — forma de payload, estados, reintentos 7 días.
- https://developers.facebook.com/documentation/business-messaging/whatsapp/webhooks/create-webhook-endpoint — handshake, `X-Hub-Signature-256`, mTLS.
- https://developers.facebook.com/documentation/business-messaging/whatsapp/support/error-codes — códigos de error.
- https://developers.facebook.com/documentation/business-messaging/whatsapp/messaging-limits — niveles de límite de mensajería.
- https://developers.facebook.com/documentation/business-messaging/whatsapp/embedded-signup/overview — onboarding, verificación, display name, números de la app Business.
- https://developers.facebook.com/documentation/business-messaging/whatsapp/messages/send-messages — formato general de envío, calidad del número.
- https://developers.facebook.com/docs/whatsapp/on-premises/sunset — fin de la On-Premises API (23/oct/2025), según resultado de búsqueda.
- https://developers.facebook.com/blog/post/2026/10/21/sunsetting-marketing-messages-on-the-cloud-api/ — retiro de marketing en Cloud API (13/oct/2027), solo según resultado de búsqueda, no leído en detalle.
- Índice de documentación mencionado por la propia Meta: https://developers.facebook.com/documentation/business-messaging/whatsapp/llms.txt.
- Especificación interna: `.github/docs/Sonrisa_Requerimientos_Funcionales_y_Flujos_v1.0.md` (RF-009, RF-010, RF-015, RF-016, FL-02, CA-04, CA-05, CA-06, sección 12, F4).

**No pudo verificarse** (intentos fallidos o páginas sin contenido útil): reglas detalladas de categorización de plantillas Utility y reclasificación; estructura exacta de los payloads `statuses`; límites de caudal (mensajes por segundo); limitaciones de coexistencia; tarifas concretas de Colombia; existencia de clave de idempotencia en la API de envío; versión vigente de Graph API; permisos exactos de la app.
