# WhatsApp Fase 2 — Integración con Meta Cloud API

Estado: **implementada y probada con un servidor simulado; envío real DESACTIVADO.** Fecha: 2026-12-17.
Marca visible: Salud & Estética Dental. «Sonrisa» es solo el nombre técnico interno.

## 1. Arquitectura

La Fase 1 (puerto `MessagingProvider`, cola `message_outbox`, idempotencia, reintentos, consentimiento, historial, pantalla) no se reconstruyó: se extendió.

```
Agenda ─evento─▶ MessagingService.enqueue ─▶ message_outbox (PENDING)
                                                  │
                         OutboxDispatcher (claim → revalidar consentimiento/teléfono/plantilla/destinatario → proveedor → registrar)
                                                  │
                    ┌─────────────────────────────┴──────────────┐
          SimulatedProvider (por defecto)            WhatsAppCloudProvider ─▶ MetaGraphClient ─HTTPS─▶ Graph API
                                                                                         ▲
Meta ─POST firmado─▶ /api/public/whatsapp/webhook ─▶ WhatsAppWebhookService (estados, bajas, estado de plantillas)
```

Componentes nuevos (`backend/src/main/java/com/sonrisa/messaging`):

| Componente | Función |
|---|---|
| `provider/MetaCloudConfig` | Lee la configuración del entorno. Nunca devuelve secretos; solo `has*` |
| `provider/MetaGraphClient` | Única clase que habla con Graph API (JDK `HttpClient`, sin librerías no oficiales): envío de plantilla, datos del número, lista de plantillas |
| `provider/MetaErrorClassifier` | Código de error de Meta → código interno + ¿reintentable? |
| `provider/WhatsAppCloudProvider` | Adaptador. `ready()` exige envío real habilitado + token + Phone Number ID |
| `application/TemplateVariables` | Recupera los valores de la plantilla desde el texto ya generado (mismo texto que ve el consultorio) |
| `application/WhatsAppWebhookService` | Verificación, HMAC, estados, bajas, estado de plantillas |
| `web/WhatsAppWebhookController` | `GET/POST /api/public/whatsapp/webhook` |
| `application/MessagingService` | Estado de preparación (`readiness`), `validateConnection`, `syncTemplates` |

Migración `V28__whatsapp_meta_cloud.sql` (necesidad demostrada): `communication_preference.recorded_by` admite NULL solo con origen `WHATSAPP` (una baja por respuesta no tiene usuario de la aplicación) y `message_template` permite actualizar el estado de aprobación (lo decide Meta).

## 2. Decisiones técnicas

1. **Cloud API directa**, sin BSP (decisión de la Fase 1). Solo plantillas, nunca texto libre.
2. **Envío real con varias llaves independientes** (todas deben cumplirse): proveedor `WHATSAPP_CLOUD` seleccionado, `real-send-enabled=true`, token y Phone Number ID, notificaciones activadas en la pantalla, plantilla `APPROVED`, consentimiento vigente y destinatario permitido. Seleccionar el proveedor o tener credenciales **nunca** activa el envío. Valor por defecto: proveedor simulado y todo apagado.
3. **Destinatarios**: lista de números de prueba (`allowed-recipients`). Vacía y `allow-any-recipient=false` ⇒ nadie recibe. Un destinatario fuera de la lista queda `BLOCKED / RECIPIENT_NOT_ALLOWED` antes de cualquier llamada.
4. **Sin doble envío**: la Cloud API no tiene clave de idempotencia. Si la conexión nunca se abrió → error reintentable (no se envió nada). Si la respuesta se perdió (timeout, corte) → `FAILED / OUTCOME_UNKNOWN`, **no se reintenta solo**. Con `SONRISA_WHATSAPP_CORRELATION_DATA_ENABLED=true` (apagado por defecto desde la Fase 2.2) cada envío lleva `biz_opaque_callback_data` = clave interna y el webhook de estado la devuelve y recupera el mensaje aunque se perdiera la respuesta; apagado, el mensaje queda `FAILED / OUTCOME_UNKNOWN` hasta que la persona administradora lo revise. El reintento manual de un resultado incierto exige confirmación explícita tras advertir que Meta pudo haber recibido el mensaje y que reenviarlo puede duplicarlo (`?confirmUncertain=true`; advertencia y confirmación auditadas; ver `WHATSAPP_FASE2_2_HARDENING.md`).
5. **Estados**: `sent < delivered < read`; nunca retroceden. Una falla tardía no deshace una entrega. Duplicados, repetidos o desordenados no cambian nada ni agregan historial (actualización con condición sobre el estado previo). *Aceptado por la API ≠ entregado*: la cola marca `SENT` al ser aceptado y `DELIVERED/READ` solo por webhook.
6. **Plantillas**: los parámetros se envían en el orden de aparición en el cuerpo (`{{1}}`, `{{2}}`…). Al crear la plantilla en Meta, el cuerpo debe seguir el orden de `body_preview` (ver `V27`). Una plantilla interna `APPROVED` no implica aprobación de Meta: el estado lo fija el webhook `message_template_status_update` o «Sincronizar plantillas». Solo se envía `APPROVED`.
7. **Bajas**: una respuesta de texto que sea exactamente una palabra de baja (por defecto `BAJA`, `STOP`; se ignoran mayúsculas, tildes y puntuación) registra `OPT_OUT` (origen WhatsApp, idempotente). El texto libre no se interpreta. Cada mensaje en cola revalida el consentimiento al enviarse, así que los reintentos respetan la baja.
8. **Sin información clínica**: solo nombre de pila, fecha, hora y nombre del consultorio (igual que la Fase 1).

## 3. Variables de configuración (entorno del servidor)

Convención del proyecto: prefijo `SONRISA_`. Los secretos solo en el entorno, nunca en `application.properties`.

| Variable | Propiedad | Por defecto |
|---|---|---|
| (`sonrisa.messaging.enabled`) | Activa el planificador de la cola | `false` |
| `SONRISA_WHATSAPP_REAL_SEND_ENABLED` | `…whatsapp.real-send-enabled` | `false` |
| `SONRISA_WHATSAPP_ACCESS_TOKEN` | token de acceso (**secreto**) | vacío |
| `SONRISA_META_PHONE_NUMBER_ID` | solo si la pantalla no lo tiene | vacío |
| `SONRISA_META_WABA_ID` | solo si la pantalla no lo tiene | vacío |
| `SONRISA_META_APP_ID` | identificador de la app | vacío |
| `SONRISA_META_APP_SECRET` | firma de webhooks (**secreto**) | vacío ⇒ todo POST se rechaza |
| `SONRISA_META_WEBHOOK_VERIFY_TOKEN` | verificación de la suscripción (**secreto**) | vacío ⇒ GET se rechaza |
| `SONRISA_META_GRAPH_API_VERSION` | versión de Graph API | `v24.0` |
| `SONRISA_META_GRAPH_BASE_URL` | solo para pruebas | `https://graph.facebook.com` |
| `SONRISA_WHATSAPP_ALLOWED_RECIPIENTS` | números de prueba, E.164 separados por coma | vacío |
| `SONRISA_WHATSAPP_ALLOW_ANY_RECIPIENT` | abrir el envío a cualquier paciente | `false` |
| `SONRISA_WHATSAPP_CORRELATION_DATA_ENABLED` | incluir `biz_opaque_callback_data` en el envío (posición en el cuerpo **no confirmada** por Meta; activar solo tras la primera prueba) | `false` |

Rotar credenciales = cambiar la variable y reiniciar el servicio; no hay que tocar código. Ninguna respuesta de la API, log ni excepción incluye token, secretos, teléfonos completos ni textos de mensajes.

## 4. Endpoints

Existentes (Fase 1, sin cambios de contrato salvo campos nuevos en `GET /api/messaging/connection`): `GET/PUT /api/messaging/connection`, `GET/PUT /settings`, `GET /templates`, `GET /messages`, `GET /messages/{id}/history`, `POST /messages/process|{id}/retry|{id}/cancel`.

Nuevos:

| Método y ruta | Permiso | Qué hace |
|---|---|---|
| `POST /api/messaging/connection/validate` | `messaging:config` | Consulta de solo lectura a Meta (datos y calidad del número). No envía ni habilita nada |
| `POST /api/messaging/templates/sync` | `messaging:config` | Lee el estado de las plantillas en Meta y lo guarda |
| `GET /api/public/whatsapp/webhook` | pública | Verificación (`hub.mode`, `hub.verify_token`, `hub.challenge`) |
| `POST /api/public/whatsapp/webhook` | pública, firmada | Notificaciones (estados, respuestas, estado de plantillas) |

Estado de preparación en pantalla y API (`readiness`): `NOT_CONFIGURED`, `CONFIGURED_DISABLED`, `SIMULATION_ACTIVE`, `CONNECTION_VALIDATED`, `REAL_SEND_ENABLED`.

## 5. Seguridad del webhook

HTTPS obligatorio en el endpoint público (lo termina el proxy/balanceador; Meta no entrega a HTTP). Se valida `X-Hub-Signature-256` = `sha256=` + HMAC-SHA256 del **cuerpo original (bytes)** con el secreto de la app, con comparación en tiempo constante. Firma ausente, inválida o sin secreto configurado ⇒ 401 y no se procesa nada. Respuestas rápidas (200 tras procesar en una transacción corta). La protección contra repetición es la idempotencia de cada manejador: Meta no firma una marca de tiempo, así que una notificación repetida no cambia nada.

## 6. Qué debe completar el consultorio en Meta

1. Portfolio comercial de Meta y **verificación del negocio**.
2. Cuenta de WhatsApp Business (WABA) y **número empresarial** registrado y verificado (sin migrarlo ni vincularlo hasta que el responsable lo autorice) y nombre visible aprobado.
3. App de Meta tipo Business con el producto WhatsApp.
4. **Usuario del sistema** con token de larga duración y permisos mínimos: `whatsapp_business_messaging` (enviar), `whatsapp_business_management` (leer número y plantillas) y `business_management` (según la guía de Meta para usuarios del sistema). Fuente: `WHATSAPP_FASE2_1_PREPARACION_META.md`, sección 7.
5. Método de pago en la cuenta.
6. Crear las 4 plantillas en **español**, categoría **Utility**, con el nombre de Meta igual a `meta_name` de `V27` (`cita_confirmacion`, `cita_recordatorio`, `cita_cancelada`, `cita_reprogramada`) y el cuerpo en el orden de `body_preview`. Esperar su aprobación.
7. Configurar el webhook: URL `https://<dominio>/api/public/whatsapp/webhook`, token de verificación igual a `SONRISA_META_WEBHOOK_VERIFY_TOKEN`, suscripción a los campos `messages`, `message_template_status_update`, `template_category_update` y `message_template_quality_update`, y suscribir la app a la cuenta (`POST /{waba-id}/subscribed_apps`). Con la app en modo desarrollo algunos webhooks no se envían.
8. Revisar con asesoría el **texto de consentimiento** y la política de bajas.

## 7. Costos

No se incluyen importes. Consultar las tarifas vigentes de Colombia en la página oficial de precios de WhatsApp Business Platform (https://developers.facebook.com/documentation/business-messaging/whatsapp/pricing/). Hallazgos de la investigación: Meta cobra por mensaje de plantilla entregado; las tarifas se publican por mercado y categoría y pueden actualizarse cada trimestre; los mensajes de utilidad enviados dentro de una ventana de servicio abierta pasan a cobrarse desde el 1 de octubre de 2026.

## 8. Pruebas

> Fase 2.2 (`WHATSAPP_FASE2_2_HARDENING.md`) añade la migración `V29` (calidad y categoría de plantillas, hora del evento), `MetaCorrelationDataIntegrationTest` y 10 pruebas más en `MetaCloudIntegrationTest`; los conteos de abajo son los de la Fase 2.

Sin credenciales reales: servidor HTTP local que imita Graph API (`MetaMockServer`) y base de datos real.

- `MetaCloudIntegrationTest` (18): envío correcto y payload, correlación del identificador, plantilla no aprobada, destinatario no permitido, token inválido (190), permiso (10), plantilla (132001), límite (130429, reintentable), respuesta perdida (`OUTCOME_UNKNOWN` sin reintento y recuperación por webhook), verificación del webhook, firma ausente/errónea/alterada, `delivered`/`read`, duplicados, fuera de orden, falla tardía, mensaje desconocido, baja por «BAJA» (una sola vez, bloqueo en cola), textos que no son baja, estado de plantilla pausada, validación de conexión (no habilita envíos, no filtra secretos), validación fallida, sincronización de plantillas, permisos.
- `MetaCloudProviderUnitTest` (5): llaves de preparación, lista de destinatarios, conexión rechazada ⇒ reintentable, clasificación de errores.
- `TemplateVariablesTest` (3) y las pruebas de la Fase 1 (proveedor simulado) sin cambios.
- Frontend: estado de preparación y botones en `/whatsapp`.

Alcance de la verificación de esta fase: pruebas focalizadas del backend (paquetes `messaging`, `patient` e `identity`: 145 tests, 0 fallos, 1 omitido), pruebas del frontend de mensajería y `ng build` (solo los 2 avisos de presupuesto SCSS de agenda, ya existentes). **La suite completa del backend no se ejecutó en esta fase.**

## 9. Limitaciones y puntos por confirmar en la primera prueba real

- `biz_opaque_callback_data`: Meta documenta cómo vuelve en los webhooks de estado, pero **no** su posición, largo ni soporte en plantillas dentro del cuerpo de envío. Desde la Fase 2.2 **no se envía por defecto**; se activa con `SONRISA_WHATSAPP_CORRELATION_DATA_ENABLED=true` solo después de que la primera prueba controlada muestre que Meta lo acepta (si lo rechazara, el envío fallaría con `INVALID_PARAMETERS` sin enviar nada). Los campos del webhook `message_template_status_update` (`event`, `message_template_name`, `message_template_language`, `reason`) **sí** quedaron confirmados en la Fase 2.1.
- La versión de Graph API (`v24.0`) aparece en la documentación vigente; confirmar la última estable al habilitar y ajustar la variable.
- Los recordatorios siguen desactivados: la anticipación y la ventana de envío las define el consultorio.
- Las respuestas de usuarios con nombre de usuario sin teléfono (sin `from`) solo se asocian a un paciente si el contacto de la notificación trae un `wa_id` numérico (Fase 2.2); si no, la baja no se puede aplicar y queda una advertencia en el registro del servidor, sin datos personales.
- El «resultado incierto» aparece como `FAILED / OUTCOME_UNKNOWN` con una explicación en el historial. Desde la Fase 2.2 el reintento exige confirmación explícita en la pantalla (botón «Revisar y reintentar», aviso de duplicado y «Acepto el riesgo: reenviar»); sigue sin haber un panel aparte.

## 10. Checklist para habilitar la primera prueba real

1. [ ] Cuenta, número, usuario del sistema, método de pago y verificación del negocio listos (sección 6).
2. [ ] Plantillas aprobadas en Meta y «Sincronizar plantillas» muestra `APPROVED`.
3. [ ] Variables del servidor definidas (token, app secret, verify token, Phone Number ID, WABA ID) y HTTPS público para el webhook.
4. [ ] Webhook verificado por Meta (GET) y firmas aceptadas.
5. [ ] Pantalla: proveedor «WhatsApp Cloud API» ⇒ **Validar conexión** ⇒ «Conexión real validada».
6. [ ] Un destinatario de prueba autorizado por escrito en `SONRISA_WHATSAPP_ALLOWED_RECIPIENTS`, con consentimiento registrado.
7. [ ] `SONRISA_WHATSAPP_REAL_SEND_ENABLED=true`, notificaciones activadas y envío manual con **Procesar cola** (no el planificador).
8. [ ] Verificar `SENT → DELIVERED → READ`, una baja por «BAJA» y el bloqueo posterior.
9. [ ] Solo después: decisión del consultorio sobre recordatorios y apertura a pacientes (`allow-any-recipient`).

## 11. Referencias consultadas (2026-12-17)

- https://developers.facebook.com/docs/whatsapp/cloud-api/reference/messages/
- https://developers.facebook.com/documentation/business-messaging/whatsapp/webhooks/create-webhook-endpoint
- https://developers.facebook.com/documentation/business-messaging/whatsapp/webhooks/reference/messages/status
- https://developers.facebook.com/documentation/business-messaging/whatsapp/webhooks/reference/messages
- https://developers.facebook.com/documentation/business-messaging/whatsapp/support/error-codes
- https://developers.facebook.com/documentation/business-messaging/whatsapp/pricing/
- https://developers.facebook.com/documentation/business-messaging/whatsapp/changelog
