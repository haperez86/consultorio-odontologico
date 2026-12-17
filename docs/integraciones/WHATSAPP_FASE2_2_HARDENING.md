# WhatsApp Fase 2.2 — Endurecimiento previo a la conexión

Fecha: **2026-12-17**. Rama `feat/documents-professional-link`, base `ccea030`. **Cambios sin commitear, para revisión.**
Antecedentes: `WHATSAPP_FASE2_META_CLOUD_API.md` (arquitectura) y `WHATSAPP_FASE2_1_PREPARACION_META.md` (investigación oficial y ajustes A1–A9).
Marca visible: Salud & Estética Dental. «Sonrisa» es solo el nombre técnico interno.

Seguridad sin cambios: `sonrisa.messaging.enabled=false`, `real-send-enabled=false` (por defecto), `allow-any-recipient=false`, lista de destinatarios vacía, proveedor simulado por defecto. Ninguna llamada real a Meta (las pruebas usan un servidor local en loopback). Ningún cambio activa envíos.

---

## 1. Cambios implementados

| # | Ajuste (Fase 2.1) | Qué se hizo | Dónde |
|---|---|---|---|
| 1 | A2 — interruptor de `biz_opaque_callback_data` | Nueva propiedad `sonrisa.messaging.whatsapp.correlation-data-enabled` (`SONRISA_WHATSAPP_CORRELATION_DATA_ENABLED`), **apagada por defecto**. Apagada, el campo no viaja en la solicitud. Encendida, viaja en la raíz del cuerpo, igual que antes. Nunca vuelve el envío más permisivo | `MetaCloudConfig`, `MetaGraphClient`, `application.properties` |
| 2 | Resultado incierto (`OUTCOME_UNKNOWN`) | Sigue sin reintento automático. El reintento manual de un mensaje `FAILED / OUTCOME_UNKNOWN` exige `?confirmUncertain=true`; sin ella responde 409 con la advertencia: «Meta pudo haber recibido este mensaje. Si lo reenvía, el paciente puede recibir un duplicado.» **Nunca se afirma que el mensaje no salió.** La advertencia (intento sin confirmar, resultado `FAILURE`) y la confirmación de la persona administradora (resultado `SUCCESS`, `confirmedByAdministrator=true`) quedan en la auditoría con `warning=META_MAY_HAVE_RECEIVED_DUPLICATE_RISK`, y el historial del mensaje lo registra. En pantalla: «Revisar y reintentar» → aviso de duplicado → «Acepto el riesgo: reenviar» / «Dejarlo como está». Una falla permanente normal se reintenta como antes | `MessagingService.retry`, `MessagingController`, `history-panel.component.ts` |
| 3 | A1 — idioma `es-CO` / `es_CO` | `TemplateLanguage.candidates` prueba la forma regional (`es_CO`) y luego la base (`es`) sin importar guion, mayúsculas ni espacios. Se usa en webhook y sincronización. Antes solo se probaba el guion bajo | `TemplateLanguage`, `MessagingRepository.findTemplateId` |
| 4 | Estado de plantillas desordenado | Cada actualización guarda la hora del evento de Meta (`entry.time`); un evento más viejo que llega tarde no pisa a uno más nuevo. «Sincronizar plantillas» se aplica «ahora» y supera a cualquier evento anterior. Antes un `APPROVED` viejo podía reabrir una plantilla pausada | `MessagingRepository`, `V29` |
| 5 | A3 — categoría y calidad | Se procesan `template_category_update` (solo el cambio **terminado**, con `previous_category` y `new_category` válidos) y `message_template_quality_update` (`GREEN/YELLOW/RED/UNKNOWN`). Son campos separados de los webhooks de mensajes. La calidad aparece en la API (`qualityScore`) y en la lista de plantillas. La sincronización manual también actualiza la categoría | `WhatsAppWebhookService`, `MessagingService.syncTemplates`, `V29` |
| 6 | A4 — `ARCHIVED`, `UNARCHIVED`, `LOCKED`, `FLAGGED`, `LIMIT_EXCEEDED` | **Decisión: no cambian el estado.** Ver sección 5 | `WhatsAppWebhookService.templateUpdate` |
| 7 | A5 — paginación de plantillas | La sincronización sigue `paging.next` + `paging.cursors.after` hasta 60 páginas de 100, y se detiene si el cursor se repite. Ver sección 3 sobre su base oficial | `MetaGraphClient.templates` |
| 8 | A7 — remitente sin teléfono | Si falta `from`, se usa el `wa_id` del contacto cuyo `user_id` coincide con `from_user_id`, **solo si es numérico** (8–15 dígitos). Si no hay forma segura de identificar al paciente, la baja no se aplica y queda una advertencia sin datos personales | `WhatsAppWebhookService.inbound` |
| 9 | A8 — documentación | `WHATSAPP_FASE2_META_CLOUD_API.md` actualizado (tres permisos, `subscribed_apps`, campos suscritos, interruptor, resultado incierto) | docs |

**Migración `V29__whatsapp_template_events.sql` (aditiva):** columnas `quality_score` y `status_event_at`, `category_event_at`, `quality_event_at`, más `GRANT UPDATE` de esas columnas y de `category` al rol de la aplicación. No modifica filas ni columnas existentes y trae notas de reversión. V1–V28 no se tocaron. **No se aplicó a `sonrisa_dev`:** Flyway la aplicará cuando se reinicie el backend (no lo reinicié); las pruebas la aplicaron al esquema de pruebas.

No cambió: A6 (botones de respuesta rápida) ni A9 (plan de actualización de Graph API): requieren decisión del consultorio.

---

## 2. Contratos oficiales confirmados (consulta 2026-12-17)

| Dato | Confirmado | Fuente (`developers.facebook.com/documentation/business-messaging/whatsapp/…`) |
|---|---|---|
| `GET /{phone-number-id}` | Campos por defecto `id`, `display_phone_number`, `verified_name`, `quality_rating`; `code_verification_status` y `name_status` se piden con `fields`. `quality_rating`: `GREEN/YELLOW/RED/NA`. `code_verification_status`: `VERIFIED/UNVERIFIED` | `reference/whatsapp-business-phone-number/whatsapp-business-account-phone-number-api` |
| Forma de error | `error.message`, `error.type`, `error.code`, `error_subcode` (opcional), `fbtrace_id`; la página de códigos muestra además `error_data.details`. Respuestas 400, 401, 403, 404, 422, 429, 500 | misma página y `support/error-codes` |
| Elementos de `GET /{waba-id}/message_templates` | `category`, `components`, `id`, `language`, `name`, `status`; `paging.cursors.before/after` | `reference/whatsapp-business-account/template-api` |
| `template_category_update` | `message_template_id/name/language`, `correct_category`, `new_category`, `category_update_timestamp`, `previous_category` (cambios terminados). El aviso llega 24 h antes del cambio | `webhooks/reference/template_category_update` |
| `message_template_quality_update` | `previous_quality_score`, `new_quality_score` (`GREEN/YELLOW/RED/UNKNOWN`), `message_template_id/name/language` | `webhooks/reference/message_template_quality_update` |
| `message_template_status_update` | Eventos: `APPROVED, ARCHIVED, UNARCHIVED, DELETED, DISABLED, FLAGGED, IN_APPEAL, LIMIT_EXCEEDED, LOCKED, PAUSED, PENDING, REINSTATED, PENDING_DELETION, REJECTED` | `webhooks/reference/message_template_status_update` |
| Idioma en los webhooks de plantillas | Los ejemplos usan `en-US` (y uno `en`); la API de envío y de creación usa `en_US`. Por eso se aceptan ambas | las tres páginas de webhooks y `templates/overview` |
| `from_user_id` | Los mensajes entrantes siempre incluyen `from_user_id` y `contacts.user_id`; `from` falta cuando el usuario adoptó un nombre de usuario y su teléfono no está disponible | `webhooks/reference/messages` |
| Códigos de error | 131047, 131026, 132001, 132015, 132016, 132018, 130429, 131056, 190, 100, 80007, 131042: significados coinciden con `MetaErrorClassifier` | `support/error-codes` |

---

## 3. Aspectos no verificables con la documentación

| Aspecto | Estado | Tratamiento |
|---|---|---|
| Posición, largo y soporte en plantillas de `biz_opaque_callback_data` en el envío | No documentado | Apagado por defecto; activar solo tras la primera prueba |
| `?fields=` y `?limit=` en `GET /{waba}/message_templates` | La página solo documenta el parámetro `name`; no confirma `fields`, `limit` ni su máximo. Los campos pedidos coinciden con los que la página dice devolver | Endpoint **sin cambios**; validar en la primera prueba |
| Cómo pedir la página siguiente | La página documenta `paging.cursors` pero no `paging.next` ni el parámetro `after` | Se usa la convención estándar de Graph, con tope de páginas y corte por cursor repetido. Es solo lectura: en el peor caso la sincronización lee una sola página (como antes) |
| Permisos para `GET /{phone-number-id}` y `GET /{waba}/message_templates` | Solo se indica autenticación `bearer` | Permisos del token según la guía de Meta (`whatsapp_business_management`, `whatsapp_business_messaging`, `business_management`) |
| `status` del número (`CONNECTED`) | Aparece en la guía del número, no en el esquema de la referencia | No se usa; validamos con campos del esquema |
| Estado HTTP de cada código de error | No documentado salvo 100 y 132018 | Se clasifica por código de Meta, y por HTTP solo cuando el código es desconocido |
| Código 131030 | No aparece en la página de errores consultada | Se mantiene en el clasificador (destinatario no permitido); revisar si Meta lo reporta |
| Fecha desde la que `from` puede faltar | No documentada | La compatibilidad quedó cubierta (punto 8 de la sección 1) |
| Efecto de `ARCHIVED`, `UNARCHIVED`, `LOCKED`, `FLAGGED`, `LIMIT_EXCEEDED` sobre el envío | No documentado | Decisión de la sección 5 |
| Aviso de cambio de categoría (24 h antes) | Solo se confirma su estructura | No cambia nada hasta el cambio terminado; hoy no se muestra el aviso |

---

## 4. Pruebas ejecutadas

Contra el servidor simulado de Meta (loopback, sin credenciales reales ni mensajes reales):

- **Backend, paquetes `messaging`, `patient` e `identity`:** 159 pruebas, 0 fallos, 0 errores, 1 omitida (eran 145 antes de esta fase). La omitida ya existía.
- **Frontend, suite completa:** 63 archivos, 573 pruebas en verde (eran 571).
- **`ng build`:** correcto, con solo los dos avisos de presupuesto SCSS de la agenda que ya existían.
- **`git diff --check`:** limpio.

Cobertura nueva (`MetaCloudIntegrationTest` pasa de 18 a 28 pruebas; `MetaCorrelationDataIntegrationTest` (2) y `TemplateLanguageTest` (2) son nuevas):

| Requisito | Prueba |
|---|---|
| Campo de correlación apagado | el envío no incluye `biz_opaque_callback_data`, y el resto del contrato es el mismo |
| Campo de correlación encendido | el envío lo incluye (`CREATED_NOTICE:<cita>`); un estado que lo devuelve recupera un mensaje cuya respuesta se perdió |
| Timeout y resultado desconocido | respuesta de 2,5 s con tiempo límite de 1 s: `FAILED / OUTCOME_UNKNOWN`, una sola llamada tras dos pasadas del despachador |
| Sin reintentos automáticos peligrosos | sin correlación, un estado `delivered` no recupera ese mensaje; sin confirmación el reintento manual da 409; con confirmación queda `PENDING`, se envía, el historial lo registra y la auditoría guarda la advertencia y la confirmación |
| Falla permanente normal | se reintenta sin la confirmación de resultado incierto |
| Consulta y paginación de plantillas | dos páginas, segunda con `after=CUR1`; cursor repetido ⇒ exactamente dos llamadas; categoría actualizada |
| Normalización de idiomas | `es-CO`, `es_CO`, `ES`, `es` resuelven la plantilla `es`; plantilla inexistente se ignora sin error |
| Webhooks duplicados y desordenados | evento repetido, evento más viejo tras uno nuevo y sincronización manual posterior a un evento: nunca retroceden |
| Estados de plantillas | `PAUSED`/`APPROVED` por webhook; plantilla pausada no se envía; eventos sin efecto documentado no cambian el estado |
| Categoría y calidad | aviso sin cambio; cambio terminado aplicado; evento viejo, categoría desconocida y valor de calidad inválido ignorados; `qualityScore` visible en la API |
| Eventos de plantilla vs mensajes | un evento `DISABLED` de plantilla no modifica el estado de un mensaje ya enviado |
| Remitente sin teléfono | se identifica por el contacto numérico; con un identificador no numérico, otro usuario o sin contacto no se aplica ninguna baja |
| Compatibilidad con la Fase 1 | `MessagingOutboxIntegrationTest` (12) y `MessagingSecurityIntegrationTest` (5) pasan sin cambios |
| Interfaz | el reintento de un resultado incierto muestra el aviso de duplicado (sin afirmar que no salió) y solo envía `confirmUncertain=true` tras aceptar el riesgo; el ordinario no |

**No ejecutado:** la suite completa del backend (solo los paquetes citados). Ningún envío real ni llamada real a Meta.

---

## 5. Decisión sobre los cinco eventos de plantilla sin efecto documentado

Meta documenta los nombres de `ARCHIVED`, `UNARCHIVED`, `LOCKED`, `FLAGGED` y `LIMIT_EXCEEDED`, pero las páginas consultadas no dicen si la plantilla puede seguir enviándose. Se evaluaron dos opciones:

- **Bloquear** (`DISABLED`/`PAUSED`): seguro, pero un `LOCKED` o `FLAGGED` puede ser solo un aviso y bloquearía una plantilla sana.
- **Ignorar** (elegida): un envío con una plantilla que Meta no acepta falla con un error **permanente** (132001, 132015, 132016) y no se reintenta; «Sincronizar plantillas» recupera el estado real. Nunca se envía algo que Meta rechaza, y no se bloquea por suposición.

Riesgo restante: mientras tanto la pantalla puede mostrar `Aprobada` para una plantilla que Meta ya no acepta; el primer envío fallido lo deja ver. Si en la primera prueba se observa el efecto real, se puede mapear con un cambio de una línea en `MetaTemplateStatus`.

---

## 6. Riesgos restantes

1. `biz_opaque_callback_data` sigue sin confirmación oficial. Apagado, un mensaje de resultado incierto no se recupera solo: requiere revisión manual en WhatsApp Manager y confirmación.
2. Un reintento confirmado por error puede duplicar el mensaje (queda auditado, pero no se evita).
3. La paginación y los parámetros `fields`/`limit` de la lista de plantillas no están confirmados; solo es lectura.
4. Un cambio de categoría pendiente (aviso de 24 h) no se muestra; la categoría se actualiza cuando Meta la cambia.
5. Los usuarios con nombre de usuario sin `wa_id` numérico no se pueden dar de baja por respuesta; hay que registrar la baja a mano.
6. La migración `V29` está pendiente de aplicarse en `sonrisa_dev` (se aplica al reiniciar el backend).
7. Sigue sin revisarse la suite completa del backend, ni existe una bandeja para las respuestas de los pacientes.
8. Pendientes de la Fase 2.1 sin cambios de código: botones de respuesta rápida (A6, decisión del consultorio), plan de actualización de Graph API (A9), tarifas de Colombia y categoría real que decida Meta.

---

## 7. Checklist actualizado para la primera conexión

Se parte del checklist de `WHATSAPP_FASE2_1_PREPARACION_META.md` (sección 11) y se agregan estos puntos.

**Antes de conectar (desarrollo)**
- [ ] Revisar y commitear estos cambios con autorización expresa.
- [ ] Reiniciar el backend para aplicar `V29` y confirmar que arranca (ese reinicio lo hace el responsable del servicio).
- [ ] Ejecutar la suite completa del backend una vez (no ejecutada en las Fases 2, 2.1 ni 2.2).

**Credenciales** (solo en el mecanismo seguro de configuración del servidor; nunca en informes ni chats)
- [ ] Token → `SONRISA_WHATSAPP_ACCESS_TOKEN`; App Secret → `SONRISA_META_APP_SECRET`; verify token → `SONRISA_META_WEBHOOK_VERIFY_TOKEN`.
- [ ] Permisos del token: `whatsapp_business_messaging`, `whatsapp_business_management`, `business_management`.

**Configuración técnica**
- [ ] Graph API `v24.0` (sin cambios).
- [ ] `SONRISA_WHATSAPP_CORRELATION_DATA_ENABLED` **sin definir** (apagado) en el primer envío.
- [ ] Webhook verificado y app suscrita a la WABA (`subscribed_apps`), con los campos `messages`, `message_template_status_update`, `template_category_update` y `message_template_quality_update`; app en modo activo.
- [ ] «Validar conexión» y «Sincronizar plantillas»: anotar si Meta acepta `fields`/`limit` y si la respuesta trae páginas.
- [ ] Cuatro plantillas aprobadas; revisar categoría y calidad que informa Meta.

**Primera prueba controlada (con autorización expresa)**
- [ ] Un único destinatario de prueba en `SONRISA_WHATSAPP_ALLOWED_RECIPIENTS`, con consentimiento registrado.
- [ ] Enviar un mensaje con la correlación **apagada**; comprobar `sent` → `delivered` por webhook.
- [ ] En un segundo paso, con autorización, encender la correlación y repetir: si Meta lo rechaza (`INVALID_PARAMETERS`), dejarla apagada y documentar el resultado.
- [ ] Responder «BAJA» desde el número de prueba y comprobar que se registra la baja.
- [ ] Anotar el efecto real de `ARCHIVED`/`LOCKED`/`FLAGGED`/`LIMIT_EXCEEDED` si ocurre alguno.

**Consultorio**
- [ ] Textos de plantilla, palabras de baja, responsable de mensajes, horarios de recordatorio, número nuevo o BSP (ver Fase 2.1).
