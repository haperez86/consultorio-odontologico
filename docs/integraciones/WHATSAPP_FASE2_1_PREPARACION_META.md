# WhatsApp Fase 2.1 — Preparación y validación de Meta Business

Fecha de consulta: **2026-12-17**. Rama `feat/documents-professional-link`, HEAD `3f311e4` (commits de la Fase 2: `443dfa9`, `702b113`, `3f311e4`).
Marca visible: Salud & Estética Dental. «Sonrisa» es solo el nombre técnico interno.
Alcance: revisión técnica y documental **de solo lectura**. No se modificó código, no se usaron credenciales, no se contactó la cuenta de Meta del consultorio y no se hizo ningún envío.

Leyenda de confianza: **[CONFIRMADO]** = se leyó en una página oficial de Meta. **[NO CONFIRMADO]** = no se encontró en las páginas consultadas; queda pendiente y no se da por cierto. **[CONOCIMIENTO PREVIO]** = dato habitual que no se verificó en esta consulta.

> Limitación de método: las páginas se leyeron mediante extracción automática. Algunas páginas de Meta devolvieron solo navegación o texto truncado, y la política de mensajería se leyó en la versión en español de `whatsappbusiness.com`. Las traducciones están marcadas. Los textos de Meta se parafrasean; no se reproducen páginas completas.

---

## 1. Resumen ejecutivo

- **La integración construida es compatible con lo que Meta documenta hoy** en envío de plantillas (parámetros posicionales en el cuerpo), estados (`sent`, `delivered`, `read`, `failed`), verificación del webhook (`hub.*`), firma HMAC-SHA256 y estructura de las notificaciones de mensajes. No se encontró ninguna diferencia que impida conectar.
- **Dos puntos siguen sin poder confirmarse solo con documentación:** la posición exacta, el largo máximo y el soporte en plantillas de `biz_opaque_callback_data` en el cuerpo de envío (Meta documenta el lado del webhook, no el del envío), y los endpoints de lectura que usamos para validar la conexión y sincronizar plantillas. Se resuelven con la primera prueba controlada; el riesgo es seguro (un campo rechazado hace fallar el envío sin que salga ningún mensaje).
- **Diferencias menores en el código** (no bloquean con idioma `es`): el idioma del webhook de plantillas puede venir con guion (`en-US`) y solo normalizamos el guion bajo; no se procesan los eventos `template_category_update` ni `message_template_quality_update`; la lectura de plantillas no pagina.
- **Hallazgo importante para el consultorio:** si el número actual está en la app WhatsApp Business, **no se puede pasar a Cloud API directamente**. Meta exige borrar primero el número de WhatsApp, y la coexistencia con la app solo se ofrece por Embedded Signup a Solution Partners/Tech Providers. Recomendación: **usar un número nuevo y dedicado** para la integración, o evaluar un proveedor oficial (BSP) si el consultorio quiere conservar la app en el mismo número. No se debe borrar ningún número sin autorización del consultorio.
- **Costos:** Meta cobra por mensaje entregado desde el 1 de julio de 2025. No se pudo leer la tarifa numérica de Colombia (la tarifa está en archivos descargables). Hay cambios de tarifas de Colombia el 1 de enero de 2027. Sección 10.
- **Graph API:** recomendación de mantener `v24.0` para la primera conexión y planificar una actualización controlada. Sección 3.
- **Estado:** lista para una **primera conexión controlada** (validación, sincronización de plantillas, webhook y un destinatario de prueba) una vez que el consultorio tenga sus activos de Meta. Todo permanece desactivado.

---

## 2. Documentación oficial consultada

Todas las URL son de `developers.facebook.com` salvo indicación. Fecha de consulta: 2026-12-17.

| Tema | URL | Versión de API | Comportamiento confirmado | Limitación / requisito adicional |
|---|---|---|---|---|
| Envío de mensajes | `/documentation/business-messaging/whatsapp/messages/send-messages` y `/docs/whatsapp/cloud-api/reference/messages` | Ejemplos con v27.0 | Respuesta `messages[0].id` + `contacts`; `message_status`: `accepted`, `held_for_quality_assessment`, `paused`. La respuesta «solo indica que la API aceptó la solicitud, no la entrega» | No documenta clave de idempotencia |
| Plantillas | `/documentation/business-messaging/whatsapp/templates/overview` | Ejemplos v27.0/v16.0 | Cuerpo con parámetros posicionales `{"type":"text","text":"…"}`; existen parámetros con nombre (`parameter_name`; formato `named`/`positional` se define al crear la plantilla, por defecto posicional) | Reglas sobre saltos de línea, tabuladores y largo de cada parámetro: no encontradas |
| Componentes de plantilla | `/documentation/business-messaging/whatsapp/templates/components` | — | Cuerpo máx. 1024 caracteres; pie máx. 60; nombre solo minúsculas, números y guion bajo | — |
| Idiomas | `/documentation/business-messaging/whatsapp/templates/supported-languages` | — | `es`, `es_CO`, `es_MX`, `es_ES` están soportados | Reglas de coincidencia entre variantes: no encontradas |
| Webhook de estados | `/documentation/business-messaging/whatsapp/webhooks/reference/messages/status` | Comportamiento v24.0+ citado | Estados `sent`, `delivered`, `read`, `failed`, `played` (solo voz); `errors[]` con `code`, `title`, `message`, `error_data.details`, `href`; `biz_opaque_callback_data` «solo se incluye si el mensaje se envió con ese dato» | Desde v24.0 el objeto `conversation` ya no viaja salvo ventana de punto de entrada gratuito |
| Webhook de mensajes entrantes | `/documentation/business-messaging/whatsapp/webhooks/reference/messages` | — | `messages[]` con `from`, `from_user_id`, `id`, `timestamp`, `type`, `text.body` | `from` puede faltar en usuarios con nombre de usuario y sin teléfono visible: Meta indica usar `from_user_id` |
| Webhook de plantillas | `/documentation/business-messaging/whatsapp/webhooks/reference/message_template_status_update` | — | Campo `message_template_status_update`; ver sección 5 | — |
| Otros campos de plantillas | `…/webhooks/reference/template_category_update` y `…/message_template_quality_update` | — | Eventos separados de cambio de categoría y de calidad | — |
| Crear el endpoint | `/documentation/business-messaging/whatsapp/webhooks/create-webhook-endpoint` y `…/webhooks/overview` | — | Verificación GET (`hub.mode`, `hub.challenge`, `hub.verify_token`); firma `X-Hub-Signature-256: sha256=…`; reintentos hasta 7 días; hasta 3 MB; certificado TLS válido (no autofirmado); mTLS opcional; Meta indica que el servidor debe deduplicar y que los eventos pueden llegar desordenados o en lotes (hasta 1000) | Límite de tiempo de respuesta: no encontrado. Si el cálculo de la firma usa el JSON con escapes unicode: no documentado |
| Suscripción | `…/webhooks/…/manage-webhooks` (solution-providers) | `<VERSION>` configurable | `POST /{waba-id}/subscribed_apps` con `Authorization: Bearer` devuelve `{"success": true}` | Algunos webhooks no se envían con la app en modo desarrollo |
| Códigos de error | `/documentation/business-messaging/whatsapp/support/error-codes` | — | Lista de códigos (0, 3, 10, 190, 200–299, 100, 130429, 131000, 131005, 131008, 131009, 131016, 131021, 131026, 131042, 131047, 131048, 131049, 131056, 132000, 132001, 132005, 132007, 132012, 132015, 132016, 133010, 80007, 4, 368) | La página no da el estado HTTP de cada uno; `131030` (lista de destinatarios de números de prueba) no figuró en la página de esta consulta |
| Versiones de Graph API | `/docs/graph-api/changelog/versions` y `/docs/graph-api/guides/versioning` | — | Ver sección 3 | — |
| Changelog de WhatsApp | `/documentation/business-messaging/whatsapp/changelog` | — | Cambios por versión citados en la sección 3 | Lectura parcial (parte resumida automáticamente) |
| Puesta en marcha | `/documentation/business-messaging/whatsapp/get-started`, `…/access-tokens`, `…/business-phone-numbers/phone-numbers`, `…/messaging-limits`, `…/embedded-signup/overview` | — | Sección 7 | Páginas de verificación del negocio y coexistencia directa devolvieron solo navegación |
| Precios | `/documentation/business-messaging/whatsapp/pricing/` | — | Sección 10 | Tarifas numéricas no legibles |
| Categorización de plantillas | `/documentation/business-messaging/whatsapp/templates/template-categorization` | — | Sección 8 | Citas de turnos no figuran como ejemplos nombrados |
| Política de mensajería | `https://whatsappbusiness.com/es-la/policy/` (redirige desde `business.whatsapp.com/policy`) | Última actualización indicada: 23-sep-2026 | Sección 9 | Texto en español; la página de política dentro de `developers.facebook.com` no devolvió contenido |

---

## 3. Versión de Graph API

| Versión | Lanzamiento | Vencimiento (índice de cambios) |
|---|---|---|
| v21.0 | 2-oct-2024 | 21-ene-2027 (se retira) |
| v22.0 | 21-ene-2025 | 20-may-2027 |
| v23.0 | 29-may-2025 | 8-oct-2027 |
| **v24.0 (la que usamos)** | 8-oct-2025 | **18-feb-2028** |
| v25.0 | 18-feb-2026 | 29-jul-2028 |
| v26.0 | 29-jul-2026 | «TBD» |

- La guía de versionado dice que **la versión más reciente es v27.0**, pero el índice de cambios lista v26.0 como la más nueva y no se leyó una página de v27.0: **discrepancia sin resolver** (probablemente el índice va con retraso). Las páginas de envío usan ejemplos con v27.0.
- Política de Meta: cada versión dura **al menos 2 años** desde su lanzamiento y deja de poder usarse 2 años después del lanzamiento de la versión siguiente. Una llamada a una versión vencida se dirige a la última versión anterior que funcione; Meta recomienda **siempre indicar la versión**. Nuestro adaptador la indica en cada URL.
- Cambios relevantes para nuestro caso: desde v23.0 existe el error 132018 (parámetros inválidos al enviar plantillas); desde v24.0 el webhook de estados ya no incluye `conversation` (no lo usamos); desde v24.0 los límites de mensajería pasan a basarse en el portafolio comercial; `played` se agregó como estado (solo voz; lo ignoramos). No se encontró un cambio que afecte la estructura del envío de plantillas ni de los webhooks que usamos. No se encontraron retiros de Cloud API anunciados para 2027.

**Recomendación:** mantener **`v24.0`** para la primera conexión controlada (soportada hasta feb-2028, y es la versión con la que se escribió y probó el adaptador; los comportamientos citados de los webhooks corresponden a v24.0+). Después de validar la integración, **planificar una actualización** a una versión posterior en un cambio aparte (cambiar solo `SONRISA_META_GRAPH_API_VERSION`, repetir las pruebas con el servidor simulado y una prueba controlada). Revisar la versión **antes de mediados de 2027** y nunca dejar que la versión configurada llegue a su vencimiento. No se cambió la versión en esta fase.

---

## 4. `biz_opaque_callback_data`

| Pregunta | Resultado |
|---|---|
| ¿Sigue existiendo? | **[CONFIRMADO]** en el webhook: cada objeto de `statuses[]` puede traer `biz_opaque_callback_data`, y su descripción dice que es la cadena que la empresa asignó a la propiedad `biz_opaque_callback_data` de la solicitud de envío |
| Posición en el cuerpo de envío | **[NO CONFIRMADO]**: ninguna de las páginas de envío leídas muestra la propiedad. La redacción oficial («propiedad de la solicitud de envío») es coherente con un campo de primer nivel, que es donde lo ponemos |
| ¿Se admite en plantillas? | **[NO CONFIRMADO]** en las páginas leídas |
| Largo y formato | **[NO CONFIRMADO]** en estas páginas. Una búsqueda (segunda fuente, no leída directamente) cita que el límite del changelog pasó de 256 a 512 caracteres. Nuestro valor mide unos 50 caracteres (`CREATED_NOTICE:<uuid>`) o algo más en recordatorios, muy por debajo de ambos |
| Aparición en webhooks | **[CONFIRMADO]** «solo se incluye si el mensaje se envió con» ese dato. El ejemplo de estado `failed` de Meta no lo muestra; la página no dice qué estados lo llevan además de la regla general |
| Después de entregar, fallar o leer | **[NO CONFIRMADO]** estado por estado. Nuestro código no depende de que venga en todos: busca primero por `wamid` y usa el dato solo si el mensaje no se encuentra |

Comparación con nuestro JSON (`MetaGraphClient.templatePayload`): `messaging_product`, `recipient_type`, `to` (solo dígitos), `type: "template"`, `template.name`, `template.language.code`, `template.components[type=body].parameters[type=text]` coinciden con el ejemplo oficial de plantillas, y `biz_opaque_callback_data` va en el primer nivel.

**Conclusión: [NO VERIFICABLE con la documentación disponible] pero probablemente correcto.** Riesgo si Meta lo rechazara: el envío falla con `INVALID_PARAMETERS` (código 100) y no sale ningún mensaje. Se resuelve en la primera prueba controlada. Ajuste recomendado (código, fase posterior): una propiedad para desactivar el campo si hiciera falta; sin él, el sistema sigue funcionando (la correlación por `wamid` y el tratamiento de resultado incierto quedan igual).

---

## 5. Estructura actual de los webhooks

### 5.1 Mensajes (`field: "messages"`) — [CONFIRMADO]

```
{ "object": "whatsapp_business_account",
  "entry": [{ "id": "<WABA_ID>", "changes": [{ "field": "messages", "value": {
      "messaging_product": "whatsapp",
      "metadata": { "display_phone_number": "...", "phone_number_id": "..." },
      "statuses": [{ "id": "wamid...", "status": "sent|delivered|read|failed|played", "timestamp": "...",
                     "recipient_id": "...", "biz_opaque_callback_data": "...", "errors": [{ "code": 131049, "title": "...", ... }] }],
      "messages": [{ "from": "...", "from_user_id": "...", "id": "wamid...", "timestamp": "...", "type": "text", "text": { "body": "..." } }]
  }}]}]}
```

Nuestro `WhatsAppWebhookService` lee exactamente `statuses[].id/status/timestamp/biz_opaque_callback_data/errors[0].code` y `messages[].type/from/text.body`. **Correcto.** Limitación: si `from` falta (usuario con nombre de usuario), no se puede asociar a un paciente y la baja por respuesta no se aplica.

### 5.2 Estado de plantillas (`field: "message_template_status_update"`) — [CONFIRMADO]

No tiene la misma estructura que los mensajes: no hay `metadata` ni `statuses`; el identificador de la WABA es `entry[].id`.

```
{ "entry": [{ "id": "<WABA_ID>", "time": 1751247548, "changes": [{ "field": "message_template_status_update", "value": {
      "event": "APPROVED", "message_template_id": 1689556908129832, "message_template_name": "order_confirmation",
      "message_template_language": "en-US", "reason": "NONE", "message_template_category": "UTILITY" }}]}],
  "object": "whatsapp_business_account" }
```

- Eventos documentados: `APPROVED`, `ARCHIVED`, `UNARCHIVED`, `DELETED`, `DISABLED`, `FLAGGED`, `IN_APPEAL`, `LIMIT_EXCEEDED`, `LOCKED`, `PAUSED`, `PENDING`, `REINSTATED`, `PENDING_DELETION`, `REJECTED`.
- `reason`: `ABUSIVE_CONTENT`, `CATEGORY_NOT_AVAILABLE` (obsoleto), `INCORRECT_CATEGORY`, `INVALID_FORMAT`, `NONE`, `PROMOTIONAL`, `SCAM`, `TAG_CONTENT_MISMATCH` (nulo si está programada para eliminarse; `NONE` en pausas).
- Campos condicionales: `disable_info.disable_date`, `other_info.title/description` (pausas y bloqueos), `rejection_info.reason/recommendation` (solo rechazos por `INVALID_FORMAT`).
- Eventos separados: `template_category_update` (`previous_category`, `new_category`, y cuando es un aviso `correct_category`, `category_update_timestamp`) y `message_template_quality_update` (`previous_quality_score`, `new_quality_score`: GREEN/YELLOW/RED/UNKNOWN). Otros campos de la cuenta: `account_update`, `phone_number_quality_update`, `phone_number_name_update`.

### 5.3 Contraste con nuestro código

| Aspecto | Código actual | Resultado |
|---|---|---|
| Nombre del campo | `message_template_status_update` | Correcto |
| `event`, `message_template_name`, `message_template_language`, `reason` | Se leen igual | Correcto |
| Eventos mapeados | `APPROVED/REINSTATED→APPROVED`, `PENDING/IN_APPEAL→PENDING`, `REJECTED`, `PAUSED`, `DISABLED/PENDING_DELETION/DELETED→DISABLED`; el resto se ignora | Seguro (nunca se adivina); decisión pendiente sobre `ARCHIVED`, `LOCKED`, `LIMIT_EXCEEDED`, `FLAGGED`, `UNARCHIVED` |
| Idioma | Compara exacto y, si falla, prueba la parte antes de `_` | **Requiere ajuste menor:** el ejemplo oficial del webhook usa guion (`en-US`) y la API de envío usa guion bajo (`en_US`). Para `es` no afecta; para `es_CO`/`es-CO` sí |
| Cambio de categoría | No se procesa | **Requiere ajuste:** una plantilla creada como Utility puede ser recategorizada por Meta; nuestra base seguiría diciendo `UTILITY` |
| Calidad de plantilla | No se procesa | Mejora recomendada (mostrar en pantalla) |

---

## 6. Diferencias encontradas en el código

Matriz solicitada. Clasificación: **Correcto** · **Requiere ajuste** · **Pendiente de decisión** · **No verificable**.

| Componente | Implementación actual | Requisito Meta vigente | Resultado | Acción |
|---|---|---|---|---|
| Envío de plantillas | `POST /{v}/{phoneNumberId}/messages`, `type: template`, parámetros de texto posicionales en el cuerpo, idioma `es`, destinatario solo con dígitos | Mismo formato en el ejemplo oficial; plantilla debe estar `APPROVED` | **Correcto** | Crear las plantillas con formato posicional (por defecto) y con el orden de la sección 8 |
| Graph API | `v24.0` configurable; siempre en la URL | Soportada hasta 18-feb-2028; última v26.0/v27.0 (discrepancia) | **Correcto** + **Pendiente de decisión** (cuándo actualizar) | Mantener y planificar actualización (sección 3) |
| Correlación de mensajes | `wamid` de la respuesta + `biz_opaque_callback_data` de primer nivel con la clave interna; un resultado perdido no se reintenta | Lado webhook confirmado; posición, largo y soporte en plantillas no documentados | **No verificable** | Primera prueba controlada; considerar interruptor de configuración (sección 13) |
| Webhook de mensajes | Lee `statuses[]` y `messages[]` como en la documentación | Estructura confirmada | **Correcto** (limitación `from` ausente) | Documentar; decidir si se manejará `from_user_id` |
| Webhook de plantillas | Procesa `message_template_status_update` | Campo y estructura confirmados | **Requiere ajuste** (menor) | Normalizar idioma `-`/`_`; procesar `template_category_update` |
| Validación HMAC | Bytes originales del cuerpo, `sha256=` + HMAC-SHA256 con el secreto de la app, comparación en tiempo constante, 401 si falla o no hay secreto | Cabecera y algoritmo confirmados; uso de escapes unicode no documentado | **Correcto** (usar los bytes crudos es lo más seguro) | Confirmar con el primer webhook real; el proxy no debe alterar el cuerpo |
| Estados de entrega | `SENT` al aceptar la API; `DELIVERED`/`READ` solo por webhook; nunca retroceden; duplicados y desorden no cambian nada; `played` se ignora | Meta advierte duplicados, desorden y lotes; la respuesta de envío no indica entrega | **Correcto** | Ninguna |
| Consentimiento y bajas | Consentimiento por canal revalidado en cada envío; baja solo por respuesta exacta `BAJA`/`STOP` (sin tildes, mayúsculas ni puntuación) | La política exige opt-in y respetar bajas pedidas dentro o fuera de WhatsApp | **Pendiente de decisión** | El consultorio decide palabras de baja y proceso para bajas por otros medios; ver sección 9 |
| Sincronización de plantillas | `GET /{v}/{waba}/message_templates?limit=100&fields=name,language,status,category`; sin paginación; la categoría no se actualiza | La lectura de plantillas por API existe, pero este endpoint concreto y su paginación no se leyeron en esta consulta | **No verificable** (+ ajuste menor) | Validar en la primera prueba; paginar si hay más de 100 |
| Validación de la conexión | `GET /{v}/{phoneNumberId}?fields=display_phone_number,verified_name,quality_rating,code_verification_status` | No leído en esta consulta | **No verificable** | Validar en la primera prueba (es de solo lectura) |
| Permisos del token | La documentación de la Fase 2 menciona dos permisos | Meta lista **tres**: `business_management`, `whatsapp_business_messaging`, `whatsapp_business_management` | **Requiere ajuste** (documentación) | Corregir `WHATSAPP_FASE2_META_CLOUD_API.md` §6 en la próxima edición |
| Suscripción de la app | No documentada | `POST /{waba}/subscribed_apps` + campos en el panel de la app | **Requiere ajuste** (documentación) | Incluido en la guía de la sección 7 |

---

## 7. Guía para crear y configurar los activos de Meta

Responsable recomendado: la persona **administradora del portafolio comercial** del consultorio (titular legal o delegado con rol de administrador). El desarrollador solo recibe los datos que se indican; nunca los secretos.

| # | Paso | Dónde | Perfil | Se obtiene | Se entrega al desarrollador | Nunca compartir |
|---|---|---|---|---|---|---|
| 1 | Crear o elegir el **portafolio comercial** | Meta Business Suite / Configuración del negocio | Administrador del negocio | Portafolio | Nombre del portafolio | Contraseña de Meta |
| 2 | **Verificar el negocio** | Configuración del negocio → Seguridad | Administrador + documentos legales | Estado «verificado» | Solo el estado | Documentos legales por chat |
| 3 | Crear/elegir la **app** (caso de uso «Conectar con clientes por WhatsApp»; selecciona el portafolio) | `developers.facebook.com` → Mis apps | Desarrollador con cuenta de Meta | **App ID** | App ID | **App Secret** (sección 12) |
| 4 | Añadir el producto WhatsApp y conectar la **cuenta de mensajería (WABA)** | Panel de la app → WhatsApp | Administrador | **WABA ID** (en el panel aparece como «Messaging account ID») | WABA ID | — |
| 5 | **Registrar el número** (número nuevo y dedicado; ver 7.1) | WhatsApp Manager | Administrador del portafolio | Número verificado, nombre visible aprobado | Número empresarial y nombre visible | Código SMS/voz, **PIN de verificación en dos pasos** |
| 6 | Confirmar **titularidad y disponibilidad** del número | — | Titular del número | — | Constancia de que el consultorio es titular | — |
| 7 | Obtener el **Phone Number ID** | Panel de la app → configuración de la API (también se lee por API) | Desarrollador | Phone Number ID | Phone Number ID | — |
| 8 | Obtener el **WABA ID** | Idem (paso 4) | — | — | WABA ID | — |
| 9 | Crear un **usuario del sistema** | Configuración del negocio → Usuarios del sistema | Administrador del negocio | Usuario del sistema | Nada | — |
| 10 | Asignar activos y permisos mínimos | Mismo lugar | Administrador | App con control «Administrar app»; WABA con «Administrar cuentas de WhatsApp Business»; permisos `business_management`, `whatsapp_business_messaging`, `whatsapp_business_management` | Nada | — |
| 11 | Generar el **token** del usuario del sistema | Mismo lugar | Administrador | Token (Meta lo describe como de larga duración o permanente; las opciones de vencimiento no figuran en la página consultada: elegir la más larga permitida y anotar la fecha de rotación) | **Nada**: el token se escribe directamente en el servidor | **El token jamás por correo, documentos ni chats** |
| 12 | Configurar el **método de pago** | Billing Hub de Meta Business Suite | Administrador de facturación | Facturación activa | Confirmación de que existe | Datos de la tarjeta |
| 13 | Configurar el **webhook** | Panel de la app → WhatsApp → Configuración | Desarrollador | Webhook verificado | URL pública; el **verify token** se define con el desarrollador y se escribe directamente en el servidor | Verify token y App Secret |
| 14 | **Suscribir** la app a la WABA y a los campos `messages` y `message_template_status_update` (opcionales: `template_category_update`, `message_template_quality_update`) | Panel de la app y `POST /{waba}/subscribed_apps` | Desarrollador | Suscripción activa | — | — |

Notas de Meta [CONFIRMADO]: un portafolio nuevo parte con un límite de **250 usuarios únicos por 24 h** fuera de ventanas de atención; se sube a 2000 verificando el negocio (o enviando 2000 plantillas entregadas con buena calidad en 30 días) y luego escala automáticamente. Hay un tope de 2 números registrados (20 si el negocio está verificado) y de 250 plantillas (hasta 6000 con negocio verificado y nombre aprobado). La aprobación de una plantilla «puede tardar hasta 24 horas». Algunos webhooks no se envían mientras la app esté en modo desarrollo: **la app debe pasar a modo activo (Live)** para recibirlos. Registrar un número exige configurar un **PIN de verificación en dos pasos**, necesario luego para cambiarlo o eliminarlo.

### 7.1 Número ya usado en la app WhatsApp Business

- Meta indica que un número que ya usa WhatsApp **no puede registrarse hasta que se elimine** de WhatsApp; la eliminación la hacen los administradores del portafolio, requiere el PIN y se bloquea si se enviaron mensajes de pago en los últimos 30 días. Eliminar la cuenta de WhatsApp implica perder el uso de ese número en la app.
- La **coexistencia** (usar el número en la app y en Cloud API a la vez) existe, pero la página consultada la describe como parte de **Embedded Signup para Solution Partners o Tech Providers**; con el acceso directo del consultorio **no parece estar disponible** (y la página directa de coexistencia solo devolvió navegación: **[NO CONFIRMADO]**). Con coexistencia el rendimiento queda fijo en 20 mensajes por segundo y no se sincronizan grupos.
- Si se usa Cloud API, **las respuestas de pacientes llegan solo al webhook**: nadie las verá a menos que exista una bandeja. Hoy la aplicación solo interpreta las bajas.
- **Recomendación:** número nuevo y dedicado para la integración, o evaluar un BSP oficial si el consultorio quiere seguir usando la app en el mismo número. **No se recomienda ni se hará ninguna desconexión o eliminación sin autorización expresa del consultorio.** Un número personal no está prohibido explícitamente en las páginas leídas, pero no se recomienda.

---

## 8. Plantillas propuestas para aprobación del consultorio

No se enviaron a Meta. Los **textos de cuerpo son exactamente los que ya están en la aplicación** (`V27__whatsapp_messaging.sql`): el sistema recupera los valores de la cita comparando el texto generado con el cuerpo guardado, así que **un cuerpo distinto en Meta provocaría el bloqueo `TEMPLATE_RENDER_MISMATCH`**. Si el consultorio quiere otro texto, hay que actualizar primero el cuerpo en la aplicación (cambio de código/migración, sección 13).

Equivalencia de variables: en la aplicación el cuerpo usa nombres (`{{nombre}}`, `{{consultorio}}`, `{{fecha}}`, `{{hora}}`); en Meta se numeran según el orden en que **aparecen en el texto** (`{{1}}` nombre, `{{2}}` consultorio, `{{3}}` fecha, `{{4}}` hora). Ese es el orden que envía el adaptador (la columna `variables` de la base lista otro orden, pero no se usa para esto). Las cuatro plantillas internas están hoy en estado `DRAFT`.

Reglas comunes: idioma `es`; formato de parámetros **posicional**; las variables se envían en orden de aparición. Ejemplos de valores para el formulario de Meta: `{{1}}` = Ana · `{{2}}` = Salud & Estética Dental · `{{3}}` = 20/01/2027 · `{{4}}` = 09:30. Pie propuesto (un solo pie, máx. 60 caracteres, sin variables): «Responda BAJA para no recibir más mensajes.» — enlaza con el manejo de bajas ya implementado y no cambia el cuerpo.

| Plantilla interna (`code`) | Nombre propuesto en Meta (`meta_name`) | Categoría propuesta | Cuerpo (orden de parámetros) |
|---|---|---|---|
| `cita_confirmacion` | `cita_confirmacion` | UTILITY | Hola {{1}}, su cita en {{2}} quedó programada para el {{3}} a las {{4}}. |
| `cita_recordatorio` | `cita_recordatorio` | UTILITY | Hola {{1}}, le recordamos su cita en {{2}} el {{3}} a las {{4}}. |
| `cita_cancelada` | `cita_cancelada` | UTILITY | Hola {{1}}, su cita en {{2}} del {{3}} a las {{4}} fue cancelada. |
| `cita_reprogramada` | `cita_reprogramada` | UTILITY | Hola {{1}}, su cita en {{2}} fue reprogramada para el {{3}} a las {{4}}. |

Variables: nombre de pila, consultorio, fecha (dd/MM/aaaa) y hora (HH:mm); no hay datos clínicos, tratamientos, procedimientos, consentimientos ni información financiera.

- **Categoría:** la definición oficial de Utility exige contenido **no promocional**, específico del usuario o esencial. Un recordatorio, una confirmación, una cancelación o una reprogramación de cita encajan en esa definición general, pero **las páginas consultadas no nombran las citas médicas como ejemplo**: queda **pendiente** la confirmación por la categorización real de Meta. Desde el 9-abr-2025, si Meta considera que una plantilla Utility es Marketing, **la aprueba como Marketing** (más cara y con otras reglas), y hay restricciones tras advertencias. Cualquier texto promocional lo haría Marketing: **no agregar ofertas ni invitaciones a otros servicios**.
- **Identificar la cita:** el texto incluye consultorio, fecha y hora. No incluye un identificador de cita ni tipo de atención, a propósito.
- **Vía de confirmación:** el cuerpo actual no ofrece una. Las páginas leídas **no confirman** botones de respuesta rápida («Confirmar»/«Cancelar») en plantillas Utility y nuestro código solo envía el componente de cuerpo y no procesa respuestas de botón. Mientras tanto la confirmación sigue por los canales del consultorio. Agregar botones, o una línea del tipo «Para confirmar o cambiar su cita, comuníquese con el consultorio», requiere decisión del consultorio y un ajuste técnico (sección 13).
- **Aprobación:** los textos definitivos los aprueba el consultorio. La revisión legal del texto de consentimiento también.

---

## 9. Consentimiento y políticas de mensajería

| Tema | Lo que dice Meta (confirmado, 2026-12-17) | Cómo lo refleja la aplicación |
|---|---|---|
| Opt-in | Solo se puede contactar a quien dio su número y **su permiso (opt-in)** para recibir mensajes posteriores de la empresa | Un mensaje solo sale si la última preferencia del canal WhatsApp es `OPT_IN` y no hay revocación del consentimiento de datos; se revalida al enviar |
| Baja / revocación | La empresa debe respetar pedidos de bloquear, detener o darse de baja, enviados dentro o fuera de WhatsApp (traducción) | Baja por «BAJA»/«STOP» exactas (idempotente) y baja manual desde la ficha del paciente. **Brecha:** un texto libre como «ya no quiero mensajes» no se interpreta |
| Canales | — | El consentimiento es **por canal**: `communicationAllowed(paciente, "WHATSAPP")`; el de WhatsApp no habilita correo ni teléfono, y viceversa |
| Ventana de atención al cliente | Se abre 24 horas con cada mensaje del usuario; cerrada, **solo plantillas aprobadas**; el texto libre solo con la ventana abierta | La aplicación **solo envía plantillas**, nunca texto libre; no depende de la ventana |
| Categorías | Utility, Marketing, Authentication; Meta puede recategorizar (sección 8) | Solo Utility; la recategorización no se detecta todavía (sección 5.3) |
| Contenido y salud | La política indica no usar WhatsApp para enviar o solicitar información de salud donde la normativa lo prohíba sin requisitos más estrictos (traducción); no compartir identificadores confidenciales | Mensajes sin datos clínicos ni financieros. La revisión legal corresponde al consultorio |
| Calidad | La calidad se mide con bloqueos, reportes, silencios y archivados de los últimos 7 días | Sin consentimiento no se envía; las bajas frenan nuevos envíos; no hay campañas |

No se modificó ningún texto legal de consentimiento. Pendientes de decisión del consultorio: palabras de baja aceptadas, cómo se atienden bajas por otros medios, y si alguien revisará las respuestas que lleguen al número.

---

## 10. Costos vigentes para Colombia

Fuente oficial: `https://developers.facebook.com/documentation/business-messaging/whatsapp/pricing/` (consultada 2026-12-17). **No se pudo leer ninguna tarifa numérica**: las tablas están en archivos descargables (CSV/XLSX) que la herramienta no pudo abrir. Por eso **no se presentan importes**.

Confirmado:

- **Modelo:** desde el **1-jul-2025** Meta cobra **por mensaje** entregado (reemplazó el cobro por conversación). Se cobran Marketing, Utility, Authentication y Service; solo se cobra al entregarse.
- **Gratuito:** mensajes dentro de una ventana de punto de entrada gratuito (la duración difiere entre páginas: 7 días vs 72 horas) y, **desde el 1-oct-2026**, los primeros **1000 mensajes de servicio al mes** por número empresarial (después se cobran).
- **Utility dentro de una ventana abierta:** era gratuito desde el 1-jul-2025; el 1-oct-2026 el tipo de precio del webhook pasó de `free_customer_service` a `regular`. Nosotros solo enviamos plantillas, normalmente fuera de la ventana, así que se cobran como Utility.
- **Colombia:** mercado con tarifa propia (código de país 57), no incluido en «Resto de Latinoamérica». Cambios publicados: **1-oct-2025** («más alto», Utility y Authentication) y **1-ene-2027** («tarifas de Utility, Authentication y Service más altas»); existe una hoja de tarifas en COP vigente desde el 1-ene-2027 (no legible). Hay descuentos por volumen para Utility y Authentication; los tramos de Colombia no se leyeron.
- **Moneda:** Meta indica que la moneda se elige al crear la cuenta de mensajería y no puede cambiarse después. No se encontró una regla explícita de si una cuenta colombiana factura en COP o USD: **confirmar al crear la cuenta**.
- **Impuestos, cargos de proveedores externos (BSP):** no figuran en las páginas leídas. Cloud API directa no agrega intermediario; un BSP sí podría cobrar aparte (sin cifras verificadas).
- **Pago:** el método de pago se configura en el Billing Hub; Meta indica que es necesario antes de enviar y «para evitar interrupciones» desde el 30-sep-2026. La facturación prepago (INR/UPI) aplica solo a India.

**Ejemplo de estimación mensual (HIPOTÉTICO, sin importes):** supuestos ilustrativos, **no son datos del consultorio**: por cita, 1 confirmación + 1 recordatorio, y un 10 % de citas con 1 cancelación o reprogramación (≈ 2,1 mensajes por cita), todos Utility y entregados.

| Escenario hipotético | Citas al mes | Mensajes entregados al mes | Costo mensual estimado |
|---|---|---|---|
| A | 100 | ≈ 210 | 210 × T |
| B | 300 | ≈ 630 | 630 × T |
| C | 600 | ≈ 1260 | 1260 × T |

`T` = tarifa de un mensaje Utility para Colombia en la hoja de tarifas oficial vigente a la fecha de uso, en la moneda de la cuenta. Completar `T` con el archivo oficial antes de decidir; no compromete al consultorio con ningún gasto.

Cloud API directa es la opción inicial. Evaluar un BSP solo si el consultorio quiere mantener la app WhatsApp Business en el mismo número (coexistencia) o prefiere soporte y facturación asistida.

---

## 11. Checklist de la primera conexión

**Información empresarial** (se puede enviar por un canal normal)
- [ ] Portafolio comercial de Meta (nombre) y administrador responsable.
- [ ] Negocio verificado (sí/no).
- [ ] WABA ID.
- [ ] App de Meta creada (App ID) y en modo activo (Live) cuando se vaya a probar el webhook.
- [ ] Número empresarial registrado y verificado, nombre visible aprobado, titularidad confirmada.
- [ ] Phone Number ID.
- [ ] Moneda de la cuenta y método de pago activo.

**Credenciales** (nunca por correo, documentos ni chats; nunca pegarlas en informes: se escriben directamente en la configuración segura del servidor)
- [ ] Token del usuario del sistema → `SONRISA_WHATSAPP_ACCESS_TOKEN`.
- [ ] App Secret → `SONRISA_META_APP_SECRET`.
- [ ] Verify token (se genera aleatorio y largo) → `SONRISA_META_WEBHOOK_VERIFY_TOKEN`.
- [ ] Fecha de rotación del token anotada.

**Configuración técnica**
- [ ] Versión de Graph API (`SONRISA_META_GRAPH_API_VERSION`, hoy `v24.0`).
- [ ] Dominio y certificado TLS válido; el servidor y el proxy descritos en la sección 12.
- [ ] Webhook verificado por Meta (GET) y suscripción de la app a la WABA.
- [ ] Campos suscritos: `messages`, `message_template_status_update` (opcionales: `template_category_update`, `message_template_quality_update`).
- [ ] Permisos del token: `business_management`, `whatsapp_business_messaging`, `whatsapp_business_management`.
- [ ] Cuatro plantillas aprobadas (sección 8) y «Sincronizar plantillas» muestra `APPROVED`.
- [ ] «Validar conexión» muestra «Conexión real validada» (esto **no** habilita envíos).

**Configuración del consultorio**
- [ ] Texto de consentimiento revisado y registro de consentimiento por paciente.
- [ ] Horarios y anticipación de recordatorios definidos (hoy vacíos y desactivados).
- [ ] Responsable de administrar los mensajes y de revisar fallas.
- [ ] Política de bajas y quién atiende respuestas.
- [ ] **Un** número de prueba autorizado por escrito → `SONRISA_WHATSAPP_ALLOWED_RECIPIENTS`.
- [ ] Autorización expresa para el primer envío real (`SONRISA_WHATSAPP_REAL_SEND_ENABLED=true` + notificaciones activadas + «Procesar cola» manual). Esta fase no lo autoriza.

---

## 12. Webhook público, HTTPS y seguridad

Requisitos de publicación (cuando llegue el momento; **hoy no se expone nada**):
- Dominio propio con **certificado TLS válido** (Meta no acepta certificados autofirmados). Terminación TLS en un proxy inverso o balanceador del consultorio/proveedor.
- Publicar **solo** la ruta `/api/public/whatsapp/webhook` (GET y POST). El resto de la aplicación no debe quedar accesible desde Internet sin la protección que corresponda.
- El proxy debe reenviar el **cuerpo sin modificarlo** (sin recodificar ni comprimir de forma que cambie los bytes) y conservar la cabecera `X-Hub-Signature-256`.
- Aceptar cuerpos de hasta 3 MB; responder 200 con rapidez (Meta reintenta hasta 7 días ante respuestas distintas de 200; el tiempo máximo de respuesta no está documentado).
- Límite de tasa y registro de accesos en el proxy; nunca registrar cuerpos ni cabeceras con secretos.
- mTLS es opcional según Meta; no se requiere.
- No usar el servidor local ni túneles públicos para pruebas reales en esta fase.

Verificación hecha en el código (lectura): verificación inicial con `hub.mode=subscribe` + token + challenge (403 si no coincide o falta el secreto); firma HMAC sobre bytes originales con comparación en tiempo constante; 401 ante firma inválida, ausente o sin secreto configurado; estados con transición con condición sobre el estado previo (duplicados, repeticiones y desorden no cambian nada ni duplican historial); lotes procesados en una transacción; las notificaciones desconocidas se ignoran. No hay tabla de deduplicación: la idempotencia de cada manejador cumple esa función porque Meta no firma una marca de tiempo.

---

## 13. Ajustes técnicos recomendados (no implementados en esta fase)

| # | Ajuste | Prioridad | Motivo |
|---|---|---|---|
| A1 | Normalizar el idioma del webhook de plantillas (`-` y `_`, `es-CO` → `es_CO` → `es`) | Media (no afecta con `es`) | Sección 5.3 |
| A2 | Propiedad para desactivar `biz_opaque_callback_data` | Recomendada **antes del primer envío** | Posición/soporte no documentados; permite reintentar sin cambiar código |
| A3 | Procesar `template_category_update` (actualizar categoría) y mostrar `message_template_quality_update` | Media | Evitar categoría desactualizada y detectar pausas por calidad |
| A4 | Decidir el mapeo de `ARCHIVED`, `UNARCHIVED`, `LOCKED`, `LIMIT_EXCEEDED`, `FLAGGED` | Baja | Hoy se ignoran (seguro) |
| A5 | Paginar `message_templates` | Baja | Hoy `limit=100` |
| A6 | Botones de respuesta rápida y manejo de respuestas de botón; bandeja de respuestas | Pendiente de decisión del consultorio | Vía de confirmación |
| A7 | Manejo de usuarios sin `from` (`from_user_id`) | Baja | Bajas por respuesta no aplicables a esos usuarios |
| A8 | Corregir la documentación de la Fase 2 (tres permisos, `subscribed_apps`, método de pago, verificación) | Baja | Sección 6 |
| A9 | Plan de actualización de Graph API | Media | Sección 3 |
| A10 | Si se cambia el texto de las plantillas, actualizar `body_preview` (migración o pantalla) antes de crearlas en Meta | Solo si el consultorio cambia los textos | Sección 8 |

Ninguno bloquea la primera conexión controlada con `es`, salvo A2, que se recomienda antes del primer envío.

---

## 14. Riesgos y limitaciones

1. **Las páginas oficiales cambian de ubicación** y algunas devolvieron solo navegación; los puntos marcados [NO CONFIRMADO] deben revalidarse en la primera conexión.
2. **Discrepancia de versión** v26.0/v27.0 sin resolver (sección 3).
3. **Tarifas de Colombia no obtenidas**; no tomar decisiones de gasto sin la hoja oficial.
4. **Categorización de las plantillas**: Meta decide y puede recategorizar a Marketing.
5. **Número en la app WhatsApp Business**: sin coexistencia directa; eliminar el número es irreversible para la app y requiere autorización del consultorio.
6. **Respuestas de pacientes sin bandeja**: pueden quedar sin atender.
7. **Resultado incierto en envíos** (`OUTCOME_UNKNOWN`): existe tratamiento, pero requiere vigilancia del responsable.
8. **Modo desarrollo de la app**: algunos webhooks no llegan hasta que la app esté en modo activo.
9. **Límites iniciales de mensajería** (250 usuarios únicos al día fuera de la ventana) hasta verificar el negocio.
10. Esta fase no ejecutó pruebas del backend ni del frontend porque **no se modificó código**.

---

## 15. Estado de seguridad durante esta fase

`sonrisa.messaging.enabled=false`, `real-send-enabled=false`, `allow-any-recipient=false`, lista de destinatarios vacía, proveedor simulado por defecto, sin credenciales, sin llamadas de envío ni webhooks reales, sin alta ni modificación de activos de Meta, sin cambios en `sonrisa_dev`. Cambiar el proveedor o completar configuraciones no habilita envíos: se requiere además el flag de envío real, las notificaciones activadas, una plantilla aprobada, consentimiento vigente y un destinatario autorizado.
