# WhatsApp — Fase 3, etapa 1: preparación de la conexión con Meta (número de prueba)

Fecha original: 2026-12-17/18 (HEAD `08b2c36`). **Actualizado el 2026-12-21** contra el código de V30 y **el 2026-12-22** con el estado observado de `sonrisa_dev` y la guía de creación de la plantilla en Meta (sección 5). **Etapa de preparación: no se envió nada, no se llamó a Meta, no se leyó ningún secreto ni `.env.local`, y no se activó ningún envío ni el planificador.** El destinatario de pruebas figura enmascarado (`+57 *** *** 9894`); el número completo no se guarda en el repositorio.

Leyenda: **[IMPL]** implementado · **[VERIF]** verificado (pruebas contra el servidor simulado de Meta o ejecución real) · **[CONFIG]** pendiente de configuración · **[VALID]** pendiente de validación contra Meta real (contrato o comportamiento sin confirmar).

**Esta integración no está validada contra Meta real ni en producción.** Todo lo marcado [VERIF] se probó contra un servidor simulado local.

Documentos relacionados: `WHATSAPP_FASE3_CONFIRMACION_CITAS.md` (diseño de V30 y decisión funcional) y `WHATSAPP_ARQUITECTURA_TECNICA.md`.

## 1. Diagnóstico

La integración está lista, en código, para una primera conexión controlada: el adaptador, los webhooks, los controles de seguridad, la confirmación por botones y la pantalla existen y están probados contra un servidor simulado de Meta. **Lo que falta no es código, sino activos y secretos de Meta, un webhook público HTTPS, la aprobación de la plantilla con sus dos botones y decisiones** (sección 9).

Estado efectivo observado el 2026-12-17/18 en el backend en ejecución: proveedor simulado, `messagingEnabled=false`, `correlationDataEnabled=false`, `realSendEnabled=false`, `allowAnyRecipient=false`, 0 destinatarios permitidos, sin token, sin App Secret, sin verify token.

**Estado observado el 2026-12-21/22 en `sonrisa_dev` (solo lectura):** Flyway en la versión 30 (`success = true`, 0 migraciones fallidas); la plantilla `REMINDER`/`es` tiene `meta_name = cita_recordatorio_confirmacion`, `DRAFT`, `confirmation_buttons = true` (ninguna otra plantilla lo tiene); 0 solicitudes de confirmación; conexión `SIMULATED`, sin WABA ID ni Phone Number ID; notificaciones y recordatorios apagados. **Qué código corre el backend en ejecución, y sus valores efectivos de `messagingEnabled` y `realSendEnabled`, no se pudieron verificar** (el endpoint exige sesión): se comprueban en la pantalla de WhatsApp (sección 10, apagado y verificación).

## 2. Qué configurar en Meta Developer (cuenta de prueba)

Fuente: documentación oficial de Meta, consultada 2026-12-17/18 (get-started, whatsapp-use-case, access-tokens, phone-numbers, webhooks/create-webhook-endpoint y overview, referencia de `message_templates`) y 2026-12-21 (componentes de plantillas, plantillas de utilidad, categorización y referencia del webhook `messages` de tipo `button`). Los ejemplos de Meta usan v23.0–v27.0; nosotros mantenemos `v24.0`.

1. Cuenta de desarrollador de Meta y un **portafolio comercial** (el que se use para la app).
2. Crear una **app** con el caso de uso «Conectar con clientes por WhatsApp». Al completar la guía de inicio Meta **genera y registra automáticamente un número de prueba** y una cuenta de mensajería de prueba. [CONFIRMADO]
3. En **WhatsApp → Configuración de la API («API Setup»)** quedan visibles la cuenta de mensajería (WABA ID) y el selector del número; la guía pide conservar el *test phone number ID* y el *Messaging account ID*. Que el Phone Number ID aparezca literalmente en ese panel: [NO CONFIRMADO] en las páginas leídas (se lee igualmente por API con `GET /{phone-number-id}`).
4. Agregar el celular de pruebas como **destinatario** en el panel de la app (no está documentado en las páginas leídas cuántos se admiten, cómo se verifica ni el error 131030: [NO CONFIRMADO], se valida en el portal).
5. **Token de acceso.** El panel genera un token de usuario de corta duración («cada pocas horas»; duración exacta [NO CONFIRMADO]). Sirve para validar y sincronizar en una sesión corta. Para algo estable: **usuario del sistema** con permisos `business_management`, `whatsapp_business_management`, `whatsapp_business_messaging` y acceso «Parcial» o «Completo» a la cuenta de mensajería (si no, error 200). [CONFIRMADO]
6. **Webhook** (App Dashboard → WhatsApp → Configuration; en apps del caso de uso: Use cases → Customize → Configuration): URL de devolución + *verify token* propio; campos `messages` y `message_template_status_update` (opcionales `template_category_update`, `message_template_quality_update`). [CONFIRMADO] **El campo `messages` es el que entrega los estados de entrega y también las respuestas de los botones** («Confirmar cita» / «Rechazar cita»): sin él, la confirmación del paciente no llega. Un toque en un botón de plantilla llega como mensaje `type: "button"` con `button.payload`, `button.text` y `context.id` (identificador del mensaje que contenía el botón). [CONFIRMADO en la referencia de Meta]
7. **Método de pago:** Meta lo pide «para empezar a enviar mensajes iniciados por la empresa»; si hace falta para el número de prueba: [NO CONFIRMADO].
8. Verificación del negocio: no se encontró como requisito de la cuenta de prueba [NO CONFIRMADO]; sí limita el escalado (250 usuarios únicos/24 h al inicio).

## 3. Identificadores y secretos

| Dato | Dónde se obtiene | Dónde va en Sonrisa | Tipo |
|---|---|---|---|
| App ID | Panel de la app | `SONRISA_META_APP_ID` (opcional, informativo) | No secreto |
| WABA ID | API Setup | Pantalla «Editar conexión» o `SONRISA_META_WABA_ID` | No secreto |
| Phone Number ID (número de prueba) | API Setup / `GET /{waba}/phone_numbers` | Pantalla o `SONRISA_META_PHONE_NUMBER_ID` | No secreto |
| Token de acceso | API Setup (temporal) o usuario del sistema | `SONRISA_WHATSAPP_ACCESS_TOKEN` | **Secreto** |
| App Secret | App → Configuración → Básica | `SONRISA_META_APP_SECRET` | **Secreto** |
| Verify token | Lo inventamos (largo y aleatorio) | `SONRISA_META_WEBHOOK_VERIFY_TOKEN` y el panel de Meta | **Secreto** |
| Destinatario autorizado | Tu celular, formato E.164 | `SONRISA_WHATSAPP_ALLOWED_RECIPIENTS` | Dato personal |

Los secretos se escriben **solo** en la configuración local del servidor (archivo local ignorado por Git, `backend/.env.local`), por ti; no por chat ni en el repositorio. Este documento no contiene ninguno.

## 4. Estado en Sonrisa

| Capacidad | Estado | Evidencia |
|---|---|---|
| Variables de entorno para token, App Secret, verify token, IDs, versión Graph, destinatarios, envío real, correlación | [IMPL] [VERIF] | `application.properties`; pantalla y API muestran solo banderas (`tokenConfigured`, etc.) |
| Valores efectivos visibles para ADMIN, solo lectura | [IMPL] [VERIF] | Fase 2.4, commit `5c2031c` |
| Verificación GET del webhook (`hub.mode/hub.verify_token/hub.challenge`) | [IMPL] [VERIF] | `MetaCloudIntegrationTest` (28) y ejecución real: 403 sin token válido |
| Firma `X-Hub-Signature-256`: HMAC-SHA256 con el App Secret sobre los bytes originales, comparación en tiempo constante, 401 si falta, es inválida o no hay secreto | [IMPL] [VERIF] | Pruebas; ejecución real: POST sin firma → 401 |
| Ruta pública del webhook (`/api/public/whatsapp/webhook`, GET y POST sin sesión, sin CSRF) | [IMPL] [VERIF] | `SecurityConfig` |
| Estados `sent/delivered/read/failed`, orden, duplicados, lotes | [IMPL] [VERIF] | Pruebas con servidor simulado |
| Eventos de plantillas (estado, categoría, calidad) | [IMPL] [VERIF] | Fase 2.2 |
| «Validar conexión» (`GET /{phone-number-id}?fields=display_phone_number,verified_name,quality_rating,code_verification_status`) | [IMPL] [VERIF contra simulado] [VALID contra Meta] | La página de Meta confirma el endpoint y esos campos |
| «Sincronizar plantillas» (`GET /{waba}/message_templates?limit=100&fields=name,language,status,category`, con paginación) | [IMPL] [VERIF contra simulado] [VALID contra Meta] | **No pide los componentes: no comprueba que la plantilla aprobada tenga botones** (sección 9, riesgo 3) |
| Envío de plantilla (`POST /{phone-number-id}/messages`, parámetros posicionales) | [IMPL] [VERIF contra simulado] [VALID contra Meta] | El cuerpo de plantilla no figuró en las páginas leídas de esta etapa (sí en la Fase 2.1) |
| Envío con botones de respuesta rápida (componentes `button` / `quick_reply` con `payload`) | [IMPL] [VERIF contra simulado] [VALID contra Meta] | La forma exacta del JSON de envío de `quick_reply` no se pudo leer en la documentación de Meta; se tomó por analogía con otros botones |
| Respuesta del paciente: tipo `button`, `button.payload`, `context.id` | [IMPL] [VERIF contra simulado] | Forma confirmada en la referencia de Meta; falta verla llegar de Meta real |
| Solicitud de confirmación, respuesta única y auditada, independiente del estado de la cita | [IMPL] [VERIF] | V30; `ConfirmationFlowIntegrationTest` (24) |
| Planificador de recordatorios (`ConfirmationScheduler`) | [IMPL] [VERIF contra simulado], **apagado** | Sección 6 |
| Compuertas de envío: proveedor `WHATSAPP_CLOUD` + `real-send-enabled` + token + Phone Number ID + notificaciones activas + plantilla `APPROVED` + consentimiento + destinatario permitido + solicitud de confirmación abierta (plantilla con botones) | [IMPL] [VERIF] | Pruebas; hoy nada de esto está activo |
| Lista de destinatarios (solo dígitos, formato E.164) | [IMPL] [VERIF] | `MetaCloudConfig` |
| `biz_opaque_callback_data` | [IMPL], **apagado** | Contrato de envío [NO CONFIRMADO]: se deja en `false` hasta confirmarlo oficialmente |

## 5. Plantilla de confirmación

Valores extraídos del código (`V27` y `V30`), no de Meta. **Nada de esto está creado ni aprobado en Meta.**

| Campo | Valor |
|---|---|
| Identificador interno (`message_template.code`) | `cita_recordatorio` (no cambia) |
| Tipo interno (`kind`) | `REMINDER` |
| Nombre en Meta (`meta_name`) | `cita_recordatorio_confirmacion` (V30; antes `cita_recordatorio`) |
| Idioma | `es` |
| Categoría configurada | `UTILITY` (propuesta: Meta decide al revisar; puede recategorizarla a marketing) [VALID] |
| Estado de aprobación en la aplicación | `DRAFT` |
| Cuerpo en la aplicación | `Hola {{nombre}}, le recordamos su cita en {{consultorio}} el {{fecha}} a las {{hora}}. Por favor indíquenos si asistirá.` |
| Variables, en orden de aparición | `nombre`, `consultorio`, `fecha`, `hora` (sin profesional, sin servicio, sin datos clínicos) |
| Cuerpo para crear en Meta (parámetros posicionales) | `Hola {{1}}, le recordamos su cita en {{2}} el {{3}} a las {{4}}. Por favor indíquenos si asistirá.` con ejemplos sintéticos |
| Botones (`confirmation_buttons = true`) | Respuesta rápida (`QUICK_REPLY`), exactamente dos |
| Botón en el índice 0 | Texto `Confirmar cita` → payload `CONFIRM:<token>` |
| Botón en el índice 1 | Texto `Rechazar cita` → payload `REJECT:<token>` |
| Payload | `CONFIRM:` o `REJECT:` seguido del token opaco de la solicitud (43 caracteres, base64url). El código acepta tokens de 20 a 64 caracteres. Meta documenta 512 como límite en otros botones: para respuesta rápida [NO CONFIRMADO]; el nuestro mide unos 51. |

Requisitos al crearla en Meta:

1. **El orden de los botones es parte del contrato.** La aplicación envía `CONFIRM:` en el índice 0 y `REJECT:` en el índice 1. Si Meta aprueba la plantilla con «Rechazar cita» en primer lugar, **el paciente que toque «Rechazar» enviaría una confirmación.** Verificar el orden en el portal antes de aprobar y antes de enviar.
2. El texto del cuerpo debe ser idéntico al de la aplicación (si no, el envío se bloquea con `TEMPLATE_RENDER_MISMATCH`).
3. Los textos de los botones son los de la plantilla en Meta; la aplicación solo envía los payloads. No se pueden cambiar sin crear una versión nueva.
4. La plantilla debe quedar `APPROVED`. Mientras no lo esté, el envío real se bloquea con `TEMPLATE_NOT_APPROVED`.
5. Las otras tres plantillas no cambian y siguen en borrador: `cita_confirmacion` (aviso de cita creada), `cita_cancelada`, `cita_reprogramada`. No llevan botones.

Pendiente de validación con Meta [VALID]: categoría definitiva y comportamiento de la revisión de una plantilla con botones de asistencia (el formato del JSON de envío se contrastó con la documentación en 5.4; faltan dos detalles menores).

### 5.1 Qué le entregamos al administrador para crear la plantilla en Meta

Se crea en el administrador de WhatsApp (WhatsApp Manager → Plantillas de mensajes) de la cuenta de mensajería (WABA) de prueba, o por API (`POST /{waba}/message_templates`). Fuente: documentación de componentes de plantillas de Meta, consultada el 2026-12-22 [CONFIRMADO]; los valores son los de la sección 5.

| Campo en Meta | Valor | Por qué importa |
|---|---|---|
| Nombre | `cita_recordatorio_confirmacion` | Debe ser idéntico a `meta_name`; si no, el envío no encuentra la plantilla |
| Idioma | **Español (`es`)**, no una variante regional (`es_CO`, `es_AR`, `es_MX`…) | La aplicación envía `language.code = "es"`. Con otra variante la plantilla «no existe» para ese código |
| Categoría | `UTILITY` (utilidad) | Propuesta; Meta decide al revisar (sección 5.3) |
| Encabezado y pie | Ninguno | La aplicación no envía parámetros de encabezado ni de pie |
| Cuerpo | `Hola {{1}}, le recordamos su cita en {{2}} el {{3}} a las {{4}}. Por favor indíquenos si asistirá.` | Idéntico al de la aplicación (si no, `TEMPLATE_RENDER_MISMATCH`). Límite de Meta: 1024 caracteres [CONFIRMADO] |
| Tipo de variables | **Posicionales** (`{{1}}`…`{{4}}`), **no con nombre** | El backend envía parámetros de texto sin `parameter_name` |
| Ejemplos de variables | Ilustrativos y sintéticos (sin datos reales): nombre de pila inventado, nombre del consultorio, fecha y hora | Meta los exige para revisar; no se usan al enviar |
| Botones | Exactamente dos, tipo **Respuesta rápida**, sin otros botones | Ver 5.2 |

Equivalente por API (cuerpo del `POST`; ejemplos sintéticos):

```json
{
  "name": "cita_recordatorio_confirmacion",
  "language": "es",
  "category": "UTILITY",
  "components": [
    { "type": "BODY",
      "text": "Hola {{1}}, le recordamos su cita en {{2}} el {{3}} a las {{4}}. Por favor indíquenos si asistirá.",
      "example": { "body_text": [["Ana", "Consultorio de ejemplo", "lunes 4 de enero", "3:30 p. m."]] } },
    { "type": "BUTTONS",
      "buttons": [ { "type": "QUICK_REPLY", "text": "Confirmar cita" },
                   { "type": "QUICK_REPLY", "text": "Rechazar cita" } ] }
  ]
}
```

El token y la llamada con credenciales los maneja el administrador; **no se pegan en el chat ni en el repositorio**.

### 5.2 Correspondencia botón → índice → payload

| Posición en la plantilla de Meta | Texto del botón | Índice enviado (`index`) | Payload enviado | Resultado al recibirlo |
|---|---|---|---|---|
| 1.º | `Confirmar cita` | `0` | `CONFIRM:<token>` | `CONFIRMADA` |
| 2.º | `Rechazar cita` | `1` | `REJECT:<token>` | `RECHAZADA` |

`<token>` es dinámico: 32 bytes aleatorios en base64url (43 caracteres), uno por solicitud de confirmación; el mismo para los dos botones y para el recordatorio adicional. Meta devuelve el payload del botón tocado en `messages[].button.payload` (junto con `button.text` y `context.id`). Código: `ConfirmationPayload.buttons` y `MetaGraphClient.templatePayload` (envío), `ConfirmationReplyService.handle` (recepción).

Mensaje completo que ve el paciente (con datos sintéticos de ejemplo): «Hola Ana, le recordamos su cita en Consultorio de ejemplo el lunes 4 de enero a las 3:30 p. m. Por favor indíquenos si asistirá.» con los botones **Confirmar cita** y **Rechazar cita**. No contiene profesional, servicio, diagnóstico ni datos clínicos.

### 5.3 Qué comprobar en Meta (antes de cualquier envío)

Solo lectura en el portal o con una consulta `GET` del administrador; **la aplicación no verifica nada de esto**:

1. **Estado:** `APPROVED`. Mientras sea `PENDING` o `REJECTED`, el envío real se bloquea.
2. **Categoría definitiva:** la que Meta asignó (`UTILITY` o `MARKETING`). Meta puede recategorizar; si queda `MARKETING`, cambian el costo y las reglas, y hay que decidir antes de enviar (si el envío sigue siendo apropiado). Si la categoría la fija la propia revisión, aparece en el evento `template_category_update` y en la sincronización.
3. **Idioma:** `es` exacto (no una variante).
4. **Nombre:** `cita_recordatorio_confirmacion`, sin sufijos.
5. **Cuerpo:** idéntico al de la aplicación, con `{{1}}`…`{{4}}` en ese orden.
6. **Botones:** exactamente dos, de tipo respuesta rápida, **«Confirmar cita» primero y «Rechazar cita» segundo**, sin botones de otro tipo.
7. **Lectura de componentes por API** (opcional pero recomendable, porque la sincronización no pide los componentes): `GET /{waba}/message_templates?name=cita_recordatorio_confirmacion&fields=name,language,status,category,components` con el token del administrador; el resultado debe mostrar el `BODY` y los dos `QUICK_REPLY` en ese orden. No pegar el token ni la respuesta completa si incluye datos de la cuenta.
8. **Sincronización en la aplicación:** «Sincronizar plantillas» debe dejar `cita_recordatorio` (`meta_name = cita_recordatorio_confirmacion`, `es`) en `APPROVED` con la categoría de Meta.

### 5.4 Diferencias posibles entre Meta y el backend

| # | Qué puede diferir | Consecuencia | Cómo se detecta |
|---|---|---|---|
| 1 | **Orden de los botones invertido** en la plantilla aprobada | «Rechazar» enviaría `CONFIRM:`. Desde el 2026-12-25 la respuesta se rechaza y se audita como `BUTTON_MISMATCH`; no se registra una confirmación equivocada, pero ninguna respuesta de esa plantilla servirá | Punto 6 de 5.3, antes del primer envío |
| 2 | Idioma aprobado distinto de `es` (p. ej. `es_CO`) | Meta rechaza el envío (plantilla inexistente en ese idioma) | Punto 3 de 5.3 |
| 3 | Variables con nombre en lugar de posicionales | Meta rechaza el envío por parámetros inválidos | Punto 5 de 5.3 |
| 4 | Texto del cuerpo distinto (puntuación, espacios) | La aplicación bloquea con `TEMPLATE_RENDER_MISMATCH` antes de llamar a Meta | Punto 5 de 5.3 |
| 5 | Plantilla aprobada sin botones, con más de dos o con botones de otro tipo | Envío rechazado, o paciente sin forma de responder | Puntos 6 y 7 de 5.3 |
| 6 | Categoría `MARKETING` | Otro costo y otras reglas; no cambia el código | Punto 2 de 5.3 |
| 7 | **`index` enviado como texto** (`"0"`, `"1"`): el código envía cadenas; los ejemplos de Meta consultados usan el número `0` | Probablemente aceptado, pero no confirmado [VALID]. Si Meta lo rechazara, el fallo se vería en el primer envío real (`INVALID_PARAMETERS`) | Primer envío real |
| 8 | Formato de envío del botón | Contrastado: Meta confirma `type: button`, `sub_type: quick_reply`, `index` base cero y `payload` por botón, y que el payload vuelve en `messages[].button.payload` [CONFIRMADO]. Los índices deben coincidir en tipo y orden con la plantilla | Primer envío real |
| 9 | `context.id` del toque ≠ `wamid` guardado al enviar | La respuesta se rechaza (`CONTEXT_MISMATCH`) | Solo con Meta real [VALID] |

Los puntos 7 y 9 no pueden validarse sin Meta. **No se propone ningún cambio de código**: no hay una diferencia comprobada entre lo que el backend envía y lo que espera recibir.

## 6. Cómo funciona el recordatorio automático (planificador)

### Componentes y frecuencia
- **`MessagingJob`** ejecuta una tarea periódica con `@Scheduled(fixedDelay = sonrisa.messaging.interval)`; por defecto `PT1M` (un minuto entre el fin de una ejecución y el comienzo de la siguiente). En cada ejecución hace dos pasos, en este orden: primero **planifica** (`ConfirmationScheduler`) y después **despacha** (`OutboxDispatcher.processDue`).
- **El job solo existe si `sonrisa.messaging.enabled=true`** (valor por defecto `false`). Por eso **activar esa propiedad activa a la vez el planificador y el despacho automático de la cola.** No hay un interruptor separado para cada uno.
- **`ConfirmationScheduler`** solo **encola** mensajes (no envía). **`OutboxDispatcher`** procesa la cola y es el único que llama al proveedor.
- El botón **«Procesar cola»** (`POST /api/messaging/messages/process`) solo despacha los mensajes que ya estén encolados. **No genera recordatorios.** Sin el job encendido, ningún recordatorio se encola.

### Qué cita genera un recordatorio
Todas las condiciones a la vez:
1. Notificaciones activas **y** recordatorios activos **y** anticipación definida (`reminderLeadMinutes`); si falta una, el planificador no encola nada.
2. Estado de la cita `PROGRAMADA` o `PENDIENTE_CONFIRMACION`.
3. La cita es futura y empieza dentro de la anticipación: `ahora < inicio ≤ ahora + reminderLeadMinutes`.
4. Todavía no existe ninguna solicitud de confirmación para esa cita **y ese horario** (cualquier estado: una ya vencida o sin contacto no se vuelve a pedir para el mismo horario).
5. Hay plantilla `REMINDER` activa. Los controles del paciente (consentimiento, teléfono válido) no impiden crear el mensaje: si fallan, queda **bloqueado** con su motivo (`NO_OPT_IN`, `CONSENT_WITHDRAWN`, `NO_PHONE`, `INVALID_PHONE`, `INACTIVE`…) y la solicitud pasa a `SIN_CONTACTO`.

Lote máximo de 100 citas por ejecución, ordenadas por hora de inicio.

### Cálculo de la anticipación
`reminderLeadMinutes` son minutos **antes del inicio** de la cita. Una cita creada cuando ya falta menos que la anticipación se recoge en la **siguiente ejecución del job** (hasta ~1 minuto después). El planificador no mira la ventana de envío: si hay `sendWindowStart/End`, el mensaje queda encolado y el despacho espera a que sea hora permitida (la solicitud puede vencer mientras tanto).

### Solicitud ya existente y duplicados
- Una cita tiene como máximo **una solicitud abierta** (índice único parcial en la base de datos).
- Clave de idempotencia del primer recordatorio: `REMINDER:<cita>:<inicio en epoch>`. Repetir la ejecución devuelve el mensaje existente y no crea otro.
- **Recordatorio adicional** (opcional, `reminderFollowupLeadMinutes`, debe ser menor que la anticipación del primero): clave `REMINDER_FOLLOWUP:<cita>:<inicio>`; comparte la solicitud y el token del primero y solo se encola mientras la solicitud siga `PENDIENTE`.
- **Frente al simulador anterior** (`ReminderService` / `appointment_reminder`): mientras los recordatorios de WhatsApp estén activos, el simulador responde 409 y su tarea no selecciona citas. Con ellos apagados, el simulador funciona como antes. No se duplican.

### Citas vencidas, canceladas o modificadas
- Citas pasadas, en curso, completadas, canceladas o ya `CONFIRMADA` por el personal **no generan** recordatorio (solo `PROGRAMADA` y `PENDIENTE_CONFIRMACION`).
- Si se **cancela** la cita, la solicitud abierta pasa a `VENCIDA` con motivo `CITA_CANCELADA`; si se **reprograma**, `CITA_REPROGRAMADA`. La cita reprogramada es una cita nueva y recibe su propia solicitud.
- Si el horario cambia por otra vía, la respuesta se rechaza (`APPOINTMENT_CHANGED`).
- Antes de enviar, el despacho vuelve a comprobar que la solicitud siga abierta; si no, bloquea con `CONFIRMATION_CLOSED`.
- Vencimiento sin respuesta: con «marcar vencida» (por defecto) el barrido de cada ejecución pasa a `VENCIDA` (`SIN_RESPUESTA`) las solicitudes cuyo plazo terminó; con «dejar pendiente» quedan `PENDIENTE` y la agenda las muestra «Sin respuesta» hasta la hora de la cita. **En ningún caso la falta de respuesta confirma la cita ni la cambia.**

### Plazo de la solicitud
`plazo = min(momento de la solicitud + confirmationWindowMinutes, inicio de la cita)`; sin ventana configurada, el plazo es el inicio de la cita.

## 7. Seguridad de la confirmación

**Confirmar o rechazar no modifica el estado operativo de la cita.** La respuesta solo actualiza la confirmación (`CONFIRMADA` / `RECHAZADA`) y la agenda la muestra aparte (decisión funcional aprobada, excepción a FL-02 y RF-016 registrada en `WHATSAPP_FASE3_CONFIRMACION_CITAS.md`). El personal decide si la cita pasa a `CONFIRMADA`, se reprograma o se cancela.

Una respuesta solo se aplica si cumple todo lo siguiente, en este orden; cada rechazo se audita como `CONFIRMATION_REPLY_REJECTED` con su motivo y **no cambia nada**:

| Control | Comportamiento | Motivo si falla |
|---|---|---|
| Firma del webhook | `X-Hub-Signature-256` válida (antes de procesar nada) | 401 |
| Payload | Debe ser `CONFIRM:<token>` o `REJECT:<token>`; cualquier otro botón o texto libre se ignora (nunca se interpreta texto como confirmación) | — |
| Identificador del mensaje | Debe venir el id de la respuesta | `MISSING_MESSAGE_ID` |
| Duplicado | Una respuesta ya aplicada (mismo id de mensaje de Meta) no hace nada; el id de respuesta es único en la base de datos | `DUPLICATE_EVENT` |
| Token opaco | 32 bytes aleatorios; identifica la solicitud. No se muestra en la API de la agenda ni se audita | `UNKNOWN_TOKEN` |
| Mensaje original (`context.id`) | Debe ser el id de un mensaje enviado **de esa solicitud** | `CONTEXT_MISMATCH` |
| Texto del botón (`button.text`) | Debe corresponder al payload: `Confirmar cita` / `Rechazar cita` | `BUTTON_MISMATCH` |
| Teléfono | El número del remitente debe coincidir (dígitos E.164) con el del paciente. La asociación nunca se hace por teléfono: el teléfono solo se comprueba | `PHONE_UNVERIFIABLE` (Meta omitió el número, p. ej. usuario con *username*), `PHONE_MISMATCH` |
| Estado de la cita | Vigente y con el mismo horario | `APPOINTMENT_CANCELLED`, `APPOINTMENT_RESCHEDULED`, `APPOINTMENT_NOT_ACTIVE`, `APPOINTMENT_CHANGED` |
| Estado de la solicitud | Debe estar `PENDIENTE`; la primera respuesta válida es definitiva | `ALREADY_ANSWERED`, `NOT_PENDING` |
| Vencimiento | Se usa la hora del toque (nunca posterior a ahora), así un webhook reintentado tarde no convierte la respuesta en tardía | `EXPIRED` |
| Aplicación atómica | `UPDATE … WHERE estado = 'PENDIENTE' AND dentro de plazo`: con dos respuestas simultáneas gana una sola | `ALREADY_ANSWERED` |

Auditoría: `CONFIRMATION_REQUESTED`, `CONFIRMATION_ANSWERED`, `CONFIRMATION_REPLY_REJECTED`, `CONFIRMATION_EXPIRED`, `CONFIRMATION_NO_CONTACT`, `CONFIRMATION_REOPENED`. Los detalles no incluyen token, teléfono ni texto del mensaje. Las respuestas rechazadas no responden nada al paciente.

Control por mensaje: sin consentimiento vigente, con teléfono inválido o con destinatario fuera de la lista permitida, el mensaje queda bloqueado y la solicitud pasa a `SIN_CONTACTO`. Un fallo **incierto** (no se sabe si Meta recibió el mensaje) no marca `SIN_CONTACTO` y exige confirmación explícita para reintentar.

Todo esto está verificado solo contra el servidor simulado [VERIF]; cómo llegan las respuestas desde Meta real [VALID].

## 8. Validaciones antes del primer mensaje

- Token, App Secret y verify token «configurados» en pantalla; ninguno visible.
- `GET` del webhook verificado por Meta; POST sin firma → 401; POST con firma correcta → 200 (probado con un cuerpo de prueba firmado localmente).
- «Validar conexión» → «Conexión real validada» (no autoriza enviar).
- Plantilla `cita_recordatorio_confirmacion` en estado `APPROVED` tras sincronizar, con cuerpo idéntico al de la aplicación.
- **Comprobación manual en el portal de Meta** (la sincronización no la hace): todos los puntos de la sección 5.3 (dos botones de respuesta rápida, «Confirmar cita» en primer lugar y «Rechazar cita» en segundo, idioma `es`, cuerpo idéntico y categoría asignada por Meta).
- Destinatarios permitidos = 1 y `allowAnyRecipient=false`; `correlationDataEnabled=false`.
- Paciente sintético con consentimiento vigente y teléfono propio; **una sola cita sintética** (sección 10).
- **Cola revisada**: en el historial, ningún mensaje `PENDING` o `SENDING` ni reintento programado (cancelar los que haya con «Cancelar»). «Procesar cola» y el job despachan cualquier mensaje pendiente; los destinatarios no permitidos quedarían bloqueados, pero no se debe depender de eso.
- Notificaciones de cita creada, cancelada y reprogramada **apagadas** durante la prueba, para que el único mensaje posible sea el recordatorio.
- Anticipación compatible: el inicio de la cita queda dentro de `reminderLeadMinutes` desde el momento de activar el job, y fuera de cualquier ventana de envío que bloquee la hora.
- Texto exacto y destinatario enmascarado revisados y aprobados por ti antes de activar. Sin diagnósticos ni datos clínicos.

## 9. Riesgos y bloqueos

1. **Webhook público desde un equipo local.** No hay un dominio con TLS del consultorio. Un túnel temporal expondría el backend completo si no se filtra: debe publicarse **solo** `/api/public/whatsapp/webhook`. En la Fase 2.1 se decidió no usar túneles; hace falta una decisión tuya (túnel filtrado solo para la prueba, o un servidor de pruebas con dominio). Sin webhook no se verán los estados de entrega **ni las respuestas de los botones**: la prueba de confirmación no se puede completar.
2. **Activar el job activa también el despacho automático.** `sonrisa.messaging.enabled=true` enciende planificador y despacho cada minuto. Se controla acotando el alcance (un destinatario, una cita, notificaciones secundarias apagadas, cola revisada) y apagándolo al terminar (sección 10). No existe hoy un modo «solo planificar» ni una acción manual para encolar un recordatorio; ambas serían funcionalidades nuevas, fuera de esta etapa.
3. **Sincronización de plantillas sin verificación de botones.** La sincronización lee solo nombre, idioma, estado y categoría. Si Meta aprueba una versión sin botones, con otro orden o con otros textos, la aplicación no lo detecta: el envío con botones podría fallar o el paciente quedaría sin forma de responder, y con un orden invertido todas las respuestas se rechazarían (`BUTTON_MISMATCH`, desde el 2026-12-25; antes, «Rechazar» confirmaba). Mitigación actual: la comprobación manual de las secciones 5.3 y 8. [VALID]
4. **JSON de envío de `quick_reply` sin probar contra Meta real.** La estructura (componente `button`, `sub_type: quick_reply`, `index` base cero, `parameters` con `payload`) coincide con la documentación de Meta (2026-12-22); queda sin confirmar si acepta `index` como texto (sección 5.4, punto 7). Un rechazo de Meta se vería como fallo del envío.
5. **Aprobación y categoría definitiva de la plantilla.** Meta puede recategorizarla a marketing (otro costo y otras reglas) o rechazarla.
6. **Webhooks en modo desarrollo.** Algunos webhooks pueden no llegar con la app en modo desarrollo; si no llega `messages` de tipo `button`, la respuesta del paciente no se registra. [VALID]
7. **Mensajes simultáneos de cita creada y recordatorio.** Si la cita se crea ya dentro de la anticipación y «cita creada» está activa, el paciente recibe ambos casi a la vez. Durante la prueba, «cita creada» queda apagada.
8. **Plantillas propias en una cuenta de prueba:** solo se confirmó `hello_world` para el número de prueba. Si no se puede crear la plantilla con botones, la prueba no es posible sin un cambio de código que **no está hecho**.
9. **Token temporal** de pocas horas: hay que renovarlo y reiniciar para probar; el token de usuario del sistema es más estable pero requiere el portafolio y permisos. Un token vencido se ve como `AUTH_INVALID` y no se reintenta.
10. **Destinatarios en el portal de Meta:** el número de prueba solo envía a los registrados allí; cuántos y cómo se verifican [NO CONFIRMADO].
11. **Teléfono omitido por Meta** (usuario con *username*): la respuesta no se aplica (`PHONE_UNVERIFIABLE`).
12. **Prueba del rechazo:** una cita tiene una sola solicitud y la primera respuesta es definitiva. Probar «Confirmar» y «Rechazar» exige dos ciclos completos, cada uno con una cita sintética nueva y su propia autorización.
13. **Datos:** la prueba requiere un paciente sintético y una cita en `sonrisa_dev` (modifica datos de desarrollo: requiere autorización).
14. **Número real del consultorio:** no se usa ni se toca. El número de prueba de Meta no se convierte en uno de producción: [NO CONFIRMADO]; la conexión de producción es una fase aparte.
15. Mensajes de pago y costos: no confirmado si el número de prueba genera cargos.
16. **Documentación contradictoria sobre `subscribed_apps`:** la Fase 2.1 registró `POST /{waba}/subscribed_apps`; la página de referencia leída después solo documenta `GET`. Nuestro código **no** llama a ese endpoint; la suscripción se haría en el panel de la app. [VALID]

## 10. Procedimiento de primera prueba con el planificador automático

Flujo que se quiere validar (decisión aprobada: planificador automático, opción A): se agenda una cita → el planificador detecta que cumple la anticipación → se genera la solicitud de confirmación → se encola el recordatorio → el despacho envía el mensaje autorizado → Meta lo entrega → el paciente pulsa «Confirmar cita» o «Rechazar cita» → el webhook procesa la respuesta → la agenda la muestra → el estado operativo de la cita no cambia.

**Esa decisión no autoriza activar el planificador ni enviar mensajes.** Cada fase pide su propia autorización; **no se mezclan ni se dan por incluidas unas en otras.**

### Autorización 1 — V30 en `sonrisa_dev` (**ya aplicada**; queda verificar el backend)
1. **V30 ya figura aplicada en `sonrisa_dev`** (Flyway v30, `success = true`, observado el 2026-12-21; quién o qué la aplicó no está registrado aquí). No hace falta reiniciar para aplicarla.
2. Pendiente de comprobar, sin enviar nada, en la pantalla de WhatsApp (con sesión): que el backend en ejecución corra el código de V30 (los ajustes nuevos aparecen vacíos y sin «undefined»: recordatorio adicional «No hay», plazo «Hasta la hora de la cita», «Marcar la solicitud como vencida»), y que los valores efectivos sean proveedor simulado, `messagingEnabled=false`, `realSendEnabled=false`, 0 destinatarios.
3. La plantilla de recordatorio ya muestra en la base el nombre de Meta `cita_recordatorio_confirmacion`, el cuerpo nuevo y `confirmation_buttons = true`.
4. Un reinicio solo hará falta si el backend en ejecución resulta ser anterior a V30, y exige autorización propia.

### Autorización 2 — Configurar la conexión real con Meta (sin enviar)
1. **Tú** creas la app y obtienes los IDs; me entregas solo **App ID, WABA ID, Phone Number ID**. **Tú** generas token, App Secret y verify token y los escribes en `backend/.env.local`; yo no los leo.
2. Decidir y levantar el webhook HTTPS filtrado a `/api/public/whatsapp/webhook` (riesgo 1). Reinicio autorizado para que el backend lea la configuración.
3. En Meta: configurar y **verificar el webhook** (GET), con los campos `messages` y `message_template_status_update`. Probar el rechazo de una firma inválida.
4. En la pantalla: elegir proveedor `WHATSAPP_CLOUD` y guardar los IDs → **«Validar conexión»** (solo lectura en Meta).
5. **Crear la plantilla** `cita_recordatorio_confirmacion` en la cuenta de prueba con los datos de la sección 5.1 → esperar su aprobación → **«Sincronizar plantillas»** (solo lectura) → **hacer las comprobaciones de la sección 5.3** (botones, orden, idioma y categoría; riesgo 3).
6. Con `messagingEnabled=false` y `realSendEnabled=false` todo lo anterior es inofensivo: no se envía ningún mensaje.

### Preparación de datos (con autorización: modifica `sonrisa_dev`)
1. Paciente **sintético** con tu celular como teléfono y consentimiento WhatsApp vigente.
2. Destinatarios permitidos = solo tu número (una entrada); `allowAnyRecipient=false`.
3. Notificaciones: cita creada, cancelada y reprogramada **apagadas**. Recordatorios activos, anticipación mayor que el tiempo que falta para la cita de prueba, plazo de respuesta razonable (por ejemplo una hora), sin recordatorio adicional, ventana de envío vacía o que incluya la hora de la prueba.
4. **No crear aún la cita** (o crearla solo cuando la activación esté autorizada): una vez dentro de la anticipación y con el job activo, se encolaría en el siguiente minuto.
5. Revisar la cola (sección 8) y mostrarme el texto exacto y el destinatario enmascarado para tu visto bueno.

### Autorización 3 — Activar el procesamiento automático
1. `sonrisa.messaging.enabled=true` en la configuración local y reinicio. **Esto activa a la vez el planificador y el despacho cada minuto.** Con `real-send-enabled=false` y proveedor simulado, el despacho no llega a Meta.
2. Confirmar en la pantalla que `messagingEnabled=true` y `realSendEnabled=false`.
3. Opcional: ensayo con el **proveedor simulado**, antes de tocar el real (cita sintética → solicitud → recordatorio simulado, visible en el historial y en la agenda como «Esperando respuesta»). Con el proveedor simulado **no se puede probar la respuesta del paciente** desde la interfaz: esa parte solo se cubre con las pruebas automáticas o con Meta real. Si se hace el ensayo, repetir la preparación de datos con una cita nueva.

### Autorización 4 — Primer mensaje real
1. Solo ahora, y con tu autorización expresa en ese momento: proveedor `WHATSAPP_CLOUD`, `real-send-enabled=true`, reinicio.
2. Crear la **única cita sintética** dentro de la anticipación.
3. En el siguiente ciclo del job: la solicitud pasa a `PENDIENTE`, el recordatorio se encola y se despacha. Ver en el historial `SENT` → `DELIVERED` → `READ` y, en la agenda, «Esperando respuesta».
4. Tocar «Confirmar cita» en tu celular. Verificar en la agenda «Paciente confirmó», hora de la respuesta, y que **el estado operativo de la cita no cambió**. Revisar la auditoría (`CONFIRMATION_REQUESTED`, `CONFIRMATION_ANSWERED`).
5. Repetir el ciclo completo con otra cita sintética para «Rechazar cita» (riesgo 12) y verificar «Paciente rechazó» y que la cita sigue vigente.
6. Opcional, para comprobar las defensas con el servidor real: volver a tocar el mismo botón (debe figurar `ALREADY_ANSWERED` o `DUPLICATE_EVENT` en la auditoría y no cambiar nada).

### Apagado y verificación (inmediatamente al terminar)
1. `real-send-enabled=false` y `sonrisa.messaging.enabled=false`; reinicio autorizado.
2. Verificar en la pantalla (valores efectivos): `messagingEnabled=false`, `realSendEnabled=false`, `allowAnyRecipient=false`, `correlationDataEnabled=false`; destinatarios permitidos = 0 (o retirar el número); notificaciones y recordatorios apagados.
3. Proveedor de vuelta al estado previsto: el simulado (o `WHATSAPP_CLOUD` solo si se decide dejar la conexión validada; en ese caso `real-send-enabled=false` mantiene los envíos bloqueados).
4. En el historial: **ningún mensaje de prueba `PENDING`, `SENDING` ni con reintento programado**; cancelar los que queden.
5. Retirar o dejar sin uso el paciente y las citas sintéticos según tu decisión; revocar o dejar vencer el token temporal.
6. Cerrar el túnel si se usó.

## 11. Estado de seguridad

Sin cambios de configuración en esta etapa: `messagingEnabled=false` (`sonrisa.messaging.enabled=false`, por defecto en `application.properties`), `correlationDataEnabled=false`, `realSendEnabled=false`, `allowAnyRecipient=false`, 0 destinatarios, proveedor simulado. Esos valores se observaron en la base (conexión simulada, interruptores apagados); los efectivos del backend en ejecución no se pudieron leer sin sesión. Sin mensajes, sin llamadas a Meta, sin lectura de `.env.local`, sin reinicios por parte de esta etapa. V30 ya está aplicada en `sonrisa_dev`. Este documento solo describe el procedimiento: no autoriza ninguno de sus pasos.
