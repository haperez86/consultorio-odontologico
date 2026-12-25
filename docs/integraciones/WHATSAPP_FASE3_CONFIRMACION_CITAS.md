# WhatsApp — Fase 3, etapa 2: confirmación y rechazo de citas (V30)

Fecha: 2026-12-21. Rama `feat/documents-professional-link`. **No se envió ningún mensaje, no se llamó a Meta, no se leyó ningún `.env`, no se reinició ningún servicio y no se hizo commit.** Todo se probó contra `MetaMockServer` con datos sintéticos.

Leyenda: **[IMPL]** implementado · **[VERIF]** verificado con pruebas · **[VALID]** pendiente de validar contra Meta real · **[CONFIG]** pendiente de configuración o decisión.

## 1. Decisión funcional aprobada (excepción a FL-02 y RF-016)

| Requisito | Dice | Se aprobó |
|---|---|---|
| FL-02 paso 6 | «Si confirma, actualiza a confirmada… Si cancela, cancela la cita.» | La respuesta actualiza **solo** `appointment_confirmation`. |
| RF-016 | «actualizar la cita según reglas» | No cambia el estado operativo: `PENDIENTE_CONFIRMACION`/`CONFIRMADA` los sigue decidiendo el personal. |

- CONFIRMAR → `CONFIRMADA`; RECHAZAR → `RECHAZADA`. Rechazar **no cancela** la cita: queda pendiente de gestión del personal.
- Siguen vigentes sin cambio: «La ausencia de respuesta al recordatorio no equivale a confirmación» (sección 8) y CA-05 («una respuesta válida actualiza una sola vez; la repetición del webhook no duplica efectos»).
- La especificación **no se editó**: esta excepción queda aquí y en `odd/tasks/whatsapp-confirmacion-citas.md` (S2). Si el consultorio la mantiene, conviene reflejarla en la próxima versión del documento funcional.

## 2. Qué existía y qué se agregó

Ya existía (no se tocó su comportamiento): outbox, adaptador simulado y Meta, controles de envío, webhook con GET/firma/estados, plantillas, consentimiento, reintentos, auditoría, pantalla de WhatsApp.

Se agregó:

| Pieza | Dónde |
|---|---|
| Tabla `appointment_confirmation`, `message_outbox.confirmation_id`, 3 ajustes en `messaging_setting`, `message_template.confirmation_buttons` | `V30__whatsapp_appointment_confirmation.sql` |
| Estado de la solicitud (abrir, responder atómicamente, vencer, sin contacto, reabrir) y su auditoría | `agenda/application/ConfirmationService`, `agenda/persistence/ConfirmationRepository` |
| Botones al enviar (`components` de tipo `button`/`quick_reply` con `payload`) | `OutboundRequest`, `MetaGraphClient.templatePayload` |
| Solicitud al encolar el recordatorio, `SIN_CONTACTO`, reapertura al reintentar a mano | `MessagingService.enqueue`, `ConfirmationMessaging`, `OutboxDispatcher` |
| Procesamiento de la respuesta del botón | `ConfirmationReplyService`, `ConfirmationPayload`, `WhatsAppWebhookService.inbound` |
| Planificador (1.er recordatorio, adicional, vencimientos) | `ConfirmationScheduler`, llamado por `MessagingJob` |
| Compuerta que aparta el simulador viejo | `ExternalReminderGate` (agenda) ← `MessagingReminderGate` (mensajería) |
| API de la agenda con la confirmación (sin token) | `AppointmentController.ConfirmationResponse` |
| Angular: etiqueta en la tarjeta, sección en el detalle, ajustes en el panel de WhatsApp | `features/agenda/*`, `features/messaging/*` |

### Modelo (V30)

`appointment_confirmation`: cita, paciente, `appointment_starts_at` (el horario al que se refiere la solicitud), `token` opaco único (32 bytes aleatorios, base64url), `status` (`PENDIENTE`, `CONFIRMADA`, `RECHAZADA`, `SIN_CONTACTO`, `VENCIDA`), `status_reason`, `requested_at`, `expires_at`, `responded_at`, `response_message_id` (único).

- Un `CHECK` impide una respuesta a medias: `CONFIRMADA`/`RECHAZADA` exigen fecha **e** id del mensaje entrante.
- Un índice único parcial permite **una sola solicitud abierta por cita**; las cerradas quedan como historial.
- **El wamid no se duplica**: vive en `message_outbox.provider_message_id` y se llega con `message_outbox.confirmation_id` (decisión D1; el recordatorio adicional comparte solicitud y token con el primero).
- Reversión manual documentada al pie de la migración. `V30` **no se aplicó** a `sonrisa_dev`: se aplicará cuando reinicies el backend (Flyway). En las pruebas sí corrió.

## 3. Cómo se procesa una respuesta

Orden de las comprobaciones (cada rechazo se audita como `CONFIRMATION_REPLY_REJECTED` con su motivo y no cambia nada):

1. Botón que no es nuestro (`payload` ≠ `CONFIRM:<token>`/`REJECT:<token>`) → se ignora, no es una respuesta de confirmación.
2. `DUPLICATE_EVENT`: ese wamid entrante ya se aplicó (idempotencia; además `response_message_id` es único).
3. `UNKNOWN_TOKEN`.
4. `CONTEXT_MISMATCH`: `context.id` debe ser el wamid de un mensaje **de esa solicitud**.
   `BUTTON_MISMATCH` (agregado el 2026-12-25): el texto del botón que leyó el paciente (`button.text`) debe corresponder a su payload, `Confirmar cita` con `CONFIRM` y `Rechazar cita` con `REJECT`, sin distinguir mayúsculas. Si la plantilla se aprobó con los botones en otro orden o con otros textos, la respuesta no se registra.
5. `PHONE_UNVERIFIABLE` (Meta omitió el número, p. ej. usuario con *username*) o `PHONE_MISMATCH` (el número del remitente no es el del paciente).
6. `APPOINTMENT_CANCELLED`, `APPOINTMENT_RESCHEDULED`, `APPOINTMENT_NOT_ACTIVE` o `APPOINTMENT_CHANGED` (el horario ya no es el de la solicitud).
7. `ALREADY_ANSWERED` (la primera respuesta es definitiva; un cambio lo hace el personal), `EXPIRED`, `NOT_PENDING`.
8. Aplicación atómica: `UPDATE … WHERE status = 'PENDIENTE' AND <límite>`; si dos respuestas llegan a la vez hay **un solo ganador** [VERIF].

La asociación nunca se hace por teléfono: el teléfono solo se **comprueba** después de identificar la solicitud por token y contexto. La hora que cuenta es la del toque (`timestamp` del evento), nunca posterior a ahora: un webhook reintentado tarde no convierte la respuesta en tardía. Ni el token ni el teléfono ni el texto del mensaje se auditan ni se registran.

## 4. Configuración (todo apagado por defecto)

Ajustes nuevos en `messaging_setting`: `reminder_followup_lead_minutes` (NULL = sin recordatorio adicional; debe ser menor que la anticipación del primero), `confirmation_window_minutes` (NULL = hasta la hora de la cita), `no_response_action` (`MARK_EXPIRED` por defecto, o `KEEP_PENDING`).

| Si el paciente no responde | `MARK_EXPIRED` | `KEEP_PENDING` |
|---|---|---|
| Al vencer el plazo | la solicitud pasa a `VENCIDA` y se rechazan respuestas posteriores | queda `PENDIENTE` y la agenda la muestra «Sin respuesta»; se acepta respuesta hasta la hora de la cita |
| La cita | no se toca | no se toca |

El recordatorio automático solo ocurre si `sonrisa.messaging.enabled=true` (existe el *job*), **y** `notifications_enabled`, **y** `reminders_enabled`, **y** hay `reminder_lead_minutes`. Se planifica solo para citas futuras `PROGRAMADA`/`PENDIENTE_CONFIRMACION` (D6), una vez por horario de cita (clave de idempotencia por cita y hora).

**Sin duplicados con el sistema viejo.** `ReminderService`/`appointment_reminder` solo **simulaba** (nunca enviaba) y movía la cita a `PENDIENTE_CONFIRMACION`. Mientras los recordatorios de WhatsApp estén activos, la simulación se aparta: el endpoint responde 409 y el *job* viejo no selecciona nada [VERIF]. Con los recordatorios apagados, el simulador funciona como antes.

## 5. Plantilla de confirmación (pendiente de aprobación de Meta)

La plantilla `REMINDER` existente (DRAFT, nunca enviada a Meta) pasa a ser la solicitud de confirmación. No se activó ni se envió nada a Meta.

| Campo | Valor propuesto |
|---|---|
| Nombre en Meta | `cita_recordatorio_confirmacion` |
| Idioma | `es` (el que usa la aplicación) |
| Categoría propuesta | `UTILITY` — **[VALID]** Meta decide al revisar |
| Cuerpo en la aplicación | `Hola {{nombre}}, le recordamos su cita en {{consultorio}} el {{fecha}} a las {{hora}}. Por favor indíquenos si asistirá.` |
| Cuerpo en Meta (posicional) | `Hola {{1}}, le recordamos su cita en {{2}} el {{3}} a las {{4}}. Por favor indíquenos si asistirá.` con ejemplos sintéticos (p. ej. «Ana», «Salud & Estética Dental», «12/12/2026», «09:00»). El orden de {{1}}–{{4}} es el orden de aparición en el cuerpo. |
| Variables | nombre, consultorio, fecha, hora. **Sin profesional** (decisión S1). Sin datos clínicos ni servicio. |
| Botón 0 | `Confirmar cita` (`QUICK_REPLY`), payload `CONFIRM:<token>` |
| Botón 1 | `Rechazar cita` (`QUICK_REPLY`), payload `REJECT:<token>` |
| Estado | `DRAFT` en la aplicación; **sin crear ni aprobar en Meta** |

Notas: el cuerpo conserva el estilo de las otras plantillas (una frase; el texto de la aplicación debe ser idéntico al aprobado o el envío se bloquea con `TEMPLATE_RENDER_MISMATCH`). Meta no admite saltos de línea dentro de un parámetro, no en el cuerpo; si prefieres el formato con líneas «Fecha:/Hora:» de tu propuesta inicial, se cambia el cuerpo antes de crearla en Meta.

Las otras tres (`cita_confirmacion` = aviso de cita creada, `cita_cancelada`, `cita_reprogramada`) no cambian. Observación: el nombre `cita_confirmacion` sugiere pedir confirmación pero solo avisa; conviene renombrarla antes de crearla en Meta (no se hizo: fuera de alcance).

## 6. Documentación oficial de Meta consultada (2026-12-21) y conclusiones

Fuente: documentación oficial de WhatsApp Business Platform (`developers.facebook.com/documentation/business-messaging/whatsapp/…`), consultada a través de Context7.

| Tema | Página | Conclusión |
|---|---|---|
| Botones de respuesta rápida | `templates/components` | Texto, hasta 10 por plantilla; si se mezclan con otros tipos deben ir agrupados (no intercalados). Con varios, `index` indica el orden. [CONFIRMADO] |
| Plantillas de utilidad | `templates/utility-templates/utility-templates` | Admiten botones de respuesta rápida. Si el contenido tiene material de marketing, Meta la **recategoriza automáticamente** a marketing. [CONFIRMADO] |
| Categorización | `templates/template-categorization` | Utilidad: típicamente por acción o solicitud del usuario, con requisitos de contenido estrictos. Que un recordatorio con botones de asistencia sea aceptado como UTILITY **no está garantizado**: [VALID] al enviarla a revisión. |
| Respuesta recibida | `webhooks/reference/messages/button` | Un toque llega en `messages[]` con `type: "button"`, `button.payload`, `button.text` y `context.id` (id del mensaje que contenía el botón). **No** llega como `interactive.button_reply` (ese es el formato de mensajes interactivos libres). [CONFIRMADO] |
| Número del remitente | misma página | `from` y `contacts[].wa_id` se omiten si el usuario adoptó un *username*; entonces solo hay `user_id`. Nuestro código lo trata como `PHONE_UNVERIFIABLE` y **no aplica** la respuesta. [CONFIRMADO] |
| Payload al enviar | varias páginas de plantillas | Valor que vuelve en `messages.button.payload` al tocar. En el envío, el componente de botón usa `type: "button"`, `sub_type`, `index` y `parameters` con `type: "payload"`; el JSON exacto para `quick_reply` se tomó por analogía con el de otros botones (la página de envío de respuesta rápida no se pudo leer): **[VALID]** contra Meta real. El límite documentado para el payload en otros botones es de 512 caracteres; el nuestro mide ~51. |

## 7. Pruebas ejecutadas

- **Backend** — `ConfirmationFlowIntegrationTest`: 24 pruebas, 24 verdes. Cubren: envío con botones y payloads; confirmar; rechazar (la cita no cambia ni se cancela); evento repetido y segundo toque; dos respuestas simultáneas (un ganador); token desconocido; botón de otra plantilla; contexto incorrecto o ausente; teléfono distinto o ausente; token de otra cita; plazo vencido (`MARK_EXPIRED` y `KEEP_PENDING`); cita cancelada, reprogramada y movida; cancelar desde la agenda cierra la solicitud; paciente sin teléfono o sin consentimiento (`SIN_CONTACTO`, nada se envía); error permanente de Meta y reintento manual; error transitorio con reintento; estados de entrega visibles en la agenda; todo apagado por defecto (incluidos valores por defecto de la base); recordatorio planificado una vez y simulador viejo apartado; recordatorio adicional compartiendo solicitud; barrido de vencidas; plazo máximo y validación de ajustes; la API no expone el token.
- **Backend completo** (`./mvnw -o test`, una sola ejecución): 940 pruebas, 60 errores, 0 fallos de aserción. Desglose:
  - 3 eran de este trabajo y se corrigieron: 1 consulta mía a `information_schema` sin acotar al esquema de prueba, y 2 pruebas viejas de `MetaCloudIntegrationTest` que buscaban el `meta_name` anterior (`cita_recordatorio`), renombrado por V30 a `cita_recordatorio_confirmacion`. Reejecutadas `ConfirmationFlowIntegrationTest` + `MetaCloudIntegrationTest`: 52 pruebas, 0 errores.
  - 57 eran `Could not run schema statement (CREATE)`. **Causa demostrada**: SQLSTATE 53300, «las conexiones restantes están reservadas a roles SUPERUSER». Cada contexto Spring cacheado conserva un pool Hikari completo (10 conexiones) y unas 20 clases de prueba configuran su propio contexto, así que al final de la suite se agota `max_connections`. Corregido acotando el pool solo en `application-test.properties` (máx. 6, mínimo ocioso 1) y haciendo que `TestSchemaInitializer` informe el error del servidor.
  - 2 son `ClinicalRecordNumberV17MigrationTest` (`se ha denegado el permiso para crear el rol`). Siguen pendientes, ver sección 9.
- **Suite completa tras las correcciones**: 940 pruebas, 0 fallos, 2 errores (solo los de CREATEROLE), 20 omitidas (suposiciones condicionales preexistentes), 4 min 47 s.
- **Frontend** (`ng test --no-watch`): 588 pruebas verdes (65 archivos): helper de estados, tarjeta, detalle y panel de ajustes. `ng build`: correcto (las dos advertencias de presupuesto de SCSS ya existían).
- No se hizo captura visual a 360/390/768/1366 px: requiere la aplicación en marcha con sesión; queda pendiente (sección 9).

### 7.1 Correcciones del 2026-12-25

- **Fallo informado después por Meta:** un estado `failed` recibido por webhook pasa la solicitud a `SIN_CONTACTO`, salvo que otro mensaje de la misma solicitud siga vigente o tenga resultado incierto, o que el paciente ya haya respondido. Si después llega un estado de entrega, la solicitud se reabre; un `sent` atrasado no la reabre.
- **Reintento manual:** un `failed` o `sent` repetido del intento anterior no altera el mensaje que volvió a la cola.
- **Dos recordatorios que fallan a la vez:** la solicitud se bloquea antes de evaluar los demás mensajes, para que termine en `SIN_CONTACTO`.
- **Texto del botón:** se agregó la comprobación `BUTTON_MISMATCH` (sección 3).
- `ConfirmationFlowIntegrationTest`: 35 pruebas.

## 8. Evidencia de que los envíos reales y automáticos siguen apagados

- La migración no enciende nada: los ajustes nuevos nacen `NULL`/`MARK_EXPIRED`; `messaging_setting`, `whatsapp_connection` y credenciales no se modificaron fuera de las pruebas.
- Valores por defecto de `application.properties` sin tocar: `sonrisa.messaging.enabled=false`, `real-send-enabled=false`, `allow-any-recipient=false`, lista de destinatarios vacía, `correlation-data-enabled=false`.
- Sin `sonrisa.messaging.enabled=true` no existe el *job* y el planificador no corre; además exige notificaciones + recordatorios + anticipación.
- Una prueba comprueba que, con valores por defecto o con solo una de las dos casillas, no se encola nada.
- No se reinició el backend, no se tocó la base `sonrisa_dev`, no se leyó ningún `.env` y ningún test salió de la máquina (solo `127.0.0.1`).

## 9. Pendientes y decisiones abiertas

0. `ClinicalRecordNumberV17MigrationTest` necesita `CREATE ROLE`, pero los roles de la aplicación son `NOCREATEROLE` por diseño (`ops/db/roles/01-superuser-setup.sql`, verificado por `AuditImmutabilityIntegrationTest`). Requiere una decisión de infraestructura de pruebas; no se concedió ningún privilegio.

1. **Aplicar V30 a `sonrisa_dev`** (al reiniciar el backend; requiere tu autorización).
2. **Crear la plantilla en Meta** (sección 5), esperar aprobación y sincronizar. Confirmar que se acepta como UTILITY.
3. **Validar contra Meta real**: JSON del envío con `quick_reply`/`payload`, y que el toque llegue como `type: "button"` con `context.id`.
4. **Webhook HTTPS público** y túnel filtrado solo a `/api/public/whatsapp/webhook` (sin cambios respecto de `WHATSAPP_FASE3_CONEXION_META_PRUEBAS.md`).
5. **Acción de reenviar desde la agenda**: no implementada (no está en el alcance de esta etapa).
6. **Paciente que se agenda dentro de la ventana del recordatorio** recibiría el aviso de «cita creada» y el recordatorio casi a la vez. Decidir si se exige una separación mínima.
7. **Estado operativo**: el personal decide a mano si una cita con confirmación pasa a `CONFIRMADA` o si una rechazada se cancela; la agenda lo muestra pero no lo automatiza.
8. **Revisión visual** responsive (360/390/768/1366) y con lector de pantalla de la sección «Confirmación del paciente» y de la etiqueta en la tarjeta.
9. Renombrar `cita_confirmacion` (aviso de cita creada) antes de crearla en Meta.
10. Recordatorio automático para citas ya `CONFIRMADA` por el personal: hoy no se envía (D6); confirmar si es lo deseado.

## 10. Primera prueba real controlada (con número de prueba de Meta, tras tu autorización)

Se sigue el procedimiento de `WHATSAPP_FASE3_CONEXION_META_PRUEBAS.md` (sección 6) con esto añadido:

1. Aplicar V30 (reinicio autorizado) y comprobar en la pantalla de WhatsApp que todo sigue apagado y el proveedor es simulado.
2. Crear la plantilla (sección 5) en la cuenta de prueba; sincronizar; verificar `APPROVED` y que el cuerpo coincide.
3. Paciente sintético con tu celular y consentimiento; cita de prueba en las próximas horas.
4. Configurar anticipación (p. ej. el tiempo hasta la cita), plazo y «marcar vencida»; activar notificaciones y recordatorios; `real-send-enabled=true`; destinatario único permitido.
5. Enviar **una** vez (cola manual «Procesar cola ahora» o el *job*), mostrándote antes el texto y el destinatario enmascarado.
6. Tocar «Confirmar cita» y ver en la agenda «Paciente confirmó» con su hora; repetir en otra cita con «Rechazar cita» y comprobar que la cita **no** cambia. Revisar la auditoría.
7. Apagar todo de nuevo.
