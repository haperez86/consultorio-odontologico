# Auditoría de WhatsApp: estado actual

- **Fecha:** 2026-12-25. **Rama:** `feat/documents-professional-link`. **Commit auditado:** `39df52c`.
- **Tipo:** solo lectura. No se modificó código, no se activó la integración, no se envió ningún mensaje, no se llamó a la API de Meta y no se leyó ningún archivo `.env`.
- **Fuentes:** código, migraciones, pruebas, `docs/integraciones/WHATSAPP_*.md`, especificación v1.0 (RF-010, RF-015 a RF-017, FL-02, sección 12, CA-04 a CA-06) y documentación oficial de Meta.

> **Actualización del 2026-12-25, posterior a la auditoría.** R-01, R-02 y R-03 se reprodujeron con pruebas y se corrigieron. R-04 se mitigó: una respuesta cuyo botón contradice su contenido ya no se registra. La sección 13 detalla los cambios. Las secciones 1 a 12 conservan el estado encontrado en `39df52c`.

## 1. Resumen ejecutivo

**La integración está construida casi por completo, pero nunca ha funcionado con WhatsApp real.** Está probada contra un proveedor simulado y un servidor que imita a Meta. Todo está apagado por defecto y ninguna plantilla consta como creada o aprobada en Meta.

| Pregunta | Respuesta |
|---|---|
| ¿Existe el código para enviar, recordar, recibir respuestas y manejar errores? | Sí |
| ¿Está probado con PostgreSQL real? | Sí, con informes del 2026-12-21. No se repitió en esta auditoría |
| ¿Está probado con Meta real? | **No** |
| ¿Se puede activar hoy para pacientes? | **No** |

Tres motivos impiden activarlo:

1. **Dependencias externas:** cuenta y número en Meta, plantillas aprobadas y una dirección HTTPS pública para el webhook.
2. **Defectos encontrados por lectura** (sección 10): un fallo de entrega informado después por Meta no avisa al personal, un cierre inesperado puede duplicar un mensaje y un error al encolar puede afectar la creación de la cita.
3. **Diferencias con la especificación:** no existe «Solicitar cambio» y la respuesta del paciente no actualiza la cita. Lo segundo figura como excepción aprobada; lo primero no tiene una decisión registrada.

### Clasificación usada

| Clasificación | Significado en este documento |
|---|---|
| IMPLEMENTADO Y VERIFICADO | Hay código y pruebas automatizadas aprobadas. **No implica prueba con Meta real** |
| IMPLEMENTADO, PERO NO VERIFICADO | Hay código, sin prueba que demuestre ese comportamiento |
| PARCIALMENTE IMPLEMENTADO | Falta una parte exigida o hay un defecto conocido |
| PENDIENTE | No existe |
| BLOQUEADO POR DEPENDENCIA EXTERNA | Depende de Meta, del consultorio o de infraestructura |

## 2. Arquitectura actual

```text
Agenda ── evento de cita ──► MessagingService ──► message_outbox (PostgreSQL)
ConfirmationScheduler ── recordatorios ──►             │
                                                       ▼
                              OutboxDispatcher ──► MessagingProvider
                              (cada minuto)          ├─ SimulatedProvider (por defecto)
                                                     └─ WhatsAppCloudProvider ──► Meta
Meta ── webhook firmado ──► WhatsAppWebhookService
                              ├─ estados del mensaje y de las plantillas
                              ├─ botones ──► ConfirmationReplyService ──► appointment_confirmation
                              └─ BAJA / STOP ──► retiro del consentimiento
```

- **Cola persistente:** el mensaje se guarda en la misma transacción que la cita y se envía después.
- **Envío en tres pasos:** reservar, llamar al proveedor y registrar. La llamada a Meta ocurre fuera de la transacción.
- **Consentimiento:** se comprueba al encolar y otra vez justo antes de enviar.
- **Barreras de envío real:** proveedor de Meta seleccionado, envío real habilitado, credenciales presentes, notificaciones activas, plantilla aprobada y destinatario permitido.

## 3. Componentes implementados

Rutas relativas a `backend/src/main/java/com/sonrisa/`, salvo indicación.

| Componente | Ubicación | Clasificación |
|---|---|---|
| Cola, claves contra duplicados e historial | `messaging/application/MessagingService`, `messaging/persistence/MessagingRepository` | IMPLEMENTADO Y VERIFICADO |
| Despachador y reintentos | `messaging/application/OutboxDispatcher` | PARCIALMENTE IMPLEMENTADO (R-02) |
| Tarea programada, cada minuto | `messaging/application/MessagingJob` | IMPLEMENTADO, PERO NO VERIFICADO en ejecución continua |
| Planificador de recordatorios y vencimientos | `messaging/application/ConfirmationScheduler` | IMPLEMENTADO Y VERIFICADO |
| Proveedor simulado | `messaging/provider/SimulatedProvider` | IMPLEMENTADO Y VERIFICADO |
| Adaptador de Meta Cloud API | `messaging/provider/WhatsAppCloudProvider`, `MetaGraphClient`, `MetaErrorClassifier` | IMPLEMENTADO Y VERIFICADO contra servidor simulado; no con Meta real |
| Webhook con firma | `messaging/web/WhatsAppWebhookController`, `messaging/application/WhatsAppWebhookService` | PARCIALMENTE IMPLEMENTADO (R-01) |
| Respuesta a los botones | `messaging/application/ConfirmationReplyService` | IMPLEMENTADO Y VERIFICADO contra eventos simulados |
| Solicitud de confirmación | `agenda/application/ConfirmationService` | IMPLEMENTADO Y VERIFICADO |
| API administrativa `/api/messaging` | `messaging/web/MessagingController` | IMPLEMENTADO Y VERIFICADO |
| Pantalla de WhatsApp | `frontend/src/app/features/messaging/` | IMPLEMENTADO Y VERIFICADO con pruebas de interfaz |
| Confirmación en agenda y panel diario | `frontend/src/app/features/agenda/`, `dashboard/` | IMPLEMENTADO Y VERIFICADO con pruebas de interfaz |
| Preferencias de comunicación | `patient/application/PrivacyService`, `frontend/.../patients/preferences-section` | IMPLEMENTADO Y VERIFICADO |
| Simulador de recordatorios anterior | `agenda/application/ReminderService` | IMPLEMENTADO Y VERIFICADO; se aparta cuando WhatsApp está activo |

### Endpoints

| Ruta | Uso | Permiso |
|---|---|---|
| `GET/PUT /api/messaging/connection` | Ver o cambiar la conexión | lectura / configuración |
| `POST /api/messaging/connection/validate` | Validar con Meta sin enviar | configuración |
| `POST /api/messaging/templates/sync`, `GET /templates` | Plantillas | configuración / lectura |
| `GET/PUT /api/messaging/settings` | Ajustes de avisos | lectura / configuración |
| `GET /api/messaging/messages`, `/{id}/history` | Historial | lectura |
| `POST /api/messaging/messages/process`, `/{id}/retry`, `/{id}/cancel` | Operar la cola | envío |
| `GET/POST /api/public/whatsapp/webhook` | Meta | Público; verificación por token (GET) y firma HMAC (POST) |

Los permisos `messaging:read`, `messaging:send` y `messaging:config` solo se asignan a ADMIN.

### Migraciones

| Versión | Contenido |
|---|---|
| V27 | Conexión, ajustes, plantillas, cola, historial inalterable y permisos |
| V28 | Baja recibida por WhatsApp sin usuario interno; sincronización de plantillas |
| V29 | Categoría y calidad de plantillas, con control de eventos atrasados |
| V30 | Solicitudes de confirmación, recordatorio adicional, plazo y botones |

Según `WHATSAPP_FASE3_CONEXION_META_PRUEBAS.md`, V30 ya figuraba aplicada en `sonrisa_dev`. No se volvió a consultar la base.

### Plantillas

Las cuatro se crearon como **borrador** en la aplicación. No contienen datos clínicos.

| Tipo | Nombre previsto en Meta | Botones |
|---|---|---|
| Aviso de cita creada | `cita_confirmacion` | No |
| Recordatorio | `cita_recordatorio_confirmacion` | Confirmar cita / Rechazar cita |
| Cancelación | `cita_cancelada` | No |
| Reprogramación | `cita_reprogramada` | No |

El nombre `cita_confirmacion` se presta a confusión: solo informa. La confirmación se pide en el recordatorio. Conviene renombrarla antes de crearla en Meta.

## 4. Flujos terminados

«Terminado» significa que el código está completo y tiene pruebas automatizadas aprobadas. **Ninguno se ha validado con Meta real.**

| Flujo | Qué hace | Clasificación |
|---|---|---|
| Aviso al crear la cita | Crea, encola una vez, envía y registra | IMPLEMENTADO Y VERIFICADO (simulado) |
| Avisos de cancelación y reprogramación | Retira pendientes, cierra la solicitud anterior y avisa | IMPLEMENTADO Y VERIFICADO (simulado) |
| Recordatorio automático | Busca citas futuras `PROGRAMADA` o `PENDIENTE_CONFIRMACION`, una vez por cita y horario; recordatorio adicional opcional | IMPLEMENTADO Y VERIFICADO (simulado) |
| Respuesta Confirmar / Rechazar | Verifica token, mensaje de origen, teléfono, cita y plazo; acepta una sola respuesta | IMPLEMENTADO Y VERIFICADO (simulado) |
| Falta de respuesta | Vence la solicitud o la deja pendiente; nunca confirma sola | IMPLEMENTADO Y VERIFICADO |
| Consentimiento | Solo envía con autorización vigente; BAJA o STOP la retira | IMPLEMENTADO Y VERIFICADO (simulado) |

**Cómo se registra el consentimiento.** El personal registra en la ficha del paciente el canal, la preferencia, cómo se obtuvo y una nota. Sin una autorización registrada no se envía. También bloquean el envío un paciente inactivo, la falta de teléfono y un consentimiento de datos rechazado o revocado.

## 5. Flujos parcialmente implementados

| Flujo | Qué funciona | Qué falta | Clasificación |
|---|---|---|---|
| Respuesta del paciente (RF-016, FL-02) | Confirmar y rechazar | «Solicitar cambio» no existe. Rechazar no cancela la cita y confirmar no la pasa a confirmada: el personal decide | PARCIALMENTE IMPLEMENTADO |
| Teléfono inválido | Se bloquea y queda «Sin contacto» | Si Meta informa el fallo después de aceptar el mensaje, la solicitud sigue como «Esperando respuesta» (R-01) | PARCIALMENTE IMPLEMENTADO |
| Mensaje rechazado o error de conexión | Errores clasificados; los temporales se reintentan hasta 3 veces con espera creciente; un resultado incierto no se reenvía solo | Recuperación segura después de un cierre inesperado (R-02) | PARCIALMENTE IMPLEMENTADO |
| Alerta y contacto manual (RF-017, CA-06) | El panel diario muestra rechazos, vencidas y «Sin contacto» | No hay opción de abrir WhatsApp con texto preparado. Los fallos de avisos sin botones solo se ven en el historial de ADMIN | PARCIALMENTE IMPLEMENTADO |
| Baja por mensaje | Reconoce BAJA y STOP como texto exacto | Otras frases, como «no me escriban más», se ignoran sin avisar a nadie | PARCIALMENTE IMPLEMENTADO |

**Sobre la excepción a RF-016.** `WHATSAPP_FASE3_CONFIRMACION_CITAS.md` registra como aprobado que la respuesta no cambie la cita. La especificación v1.0 y CA-05 aún dicen lo contrario y deben actualizarse. No se encontró una decisión que elimine «Solicitar cambio»: el diseño inicial lo contemplaba.

## 6. Funcionalidades pendientes

| Elemento | Clasificación |
|---|---|
| Botón «Solicitar cambio» y tarea para recepción | PENDIENTE; requiere decisión |
| Abrir WhatsApp manual con texto preparado | PENDIENTE |
| Mostrar al personal mensajes de texto entrantes | PENDIENTE; requiere decisión |
| Comprobar que la plantilla aprobada tenga los botones y el orden esperados | PENDIENTE |
| Reenviar la solicitud desde la agenda | PENDIENTE; fuera del alcance previo |
| Alertas por credencial vencida, plantilla pausada o webhook caído (sección 12.3) | PENDIENTE; el estado de las plantillas se guarda, pero no se encontró una alerta activa |
| Definir anticipación, horario de envío y plazo | PENDIENTE; la especificación propone 24 horas y hoy está sin valor |
| Primera prueba con Meta real | BLOQUEADO POR DEPENDENCIA EXTERNA |

## 7. Dependencias de Meta

| Dependencia | Estado en Sonrisa | Clasificación |
|---|---|---|
| Uso de Cloud API | Adaptador listo; versión por defecto v24.0 | IMPLEMENTADO, PERO NO VERIFICADO con Meta |
| Cuenta empresarial, aplicación y cuenta de WhatsApp | No constan creadas en el repositorio | BLOQUEADO POR DEPENDENCIA EXTERNA |
| Número de teléfono e identificadores | Variables previstas | BLOQUEADO POR DEPENDENCIA EXTERNA |
| Token de acceso | Solo por variable de entorno; nunca se guarda en la base | BLOQUEADO POR DEPENDENCIA EXTERNA |
| Webhook | Verificación y firma listas; no hay dirección HTTPS pública | BLOQUEADO POR DEPENDENCIA EXTERNA |
| Plantillas | Textos preparados; Meta decide aprobación y categoría | BLOQUEADO POR DEPENDENCIA EXTERNA |
| Estados enviado, entregado, leído y fallido | Procesados sin retroceder | IMPLEMENTADO, PERO NO VERIFICADO con Meta |

**Confirmado en la documentación oficial (2026-12-25):**

- La versión más reciente de Graph API es v27.0. La v24.0 está disponible hasta el 2028-02-18: no es urgente cambiarla, pero conviene decidir la versión antes de la prueba real. [Registro de versiones](https://developers.facebook.com/docs/graph-api/changelog/)
- Meta reintenta los webhooks fallidos hasta 7 días y puede entregar duplicados. [Webhooks](https://developers.facebook.com/documentation/business-messaging/whatsapp/webhooks/overview)
- La autorización del paciente puede obtenerse en persona o en papel, conforme a la ley aplicable. [Opt-in](https://developers.facebook.com/documentation/business-messaging/whatsapp/getting-opt-in)
- El toque de un botón de plantilla llega como `type: "button"`, con `context.id`, y el teléfono puede faltar. Es el formato que espera el código. [Formato](https://developers.facebook.com/documentation/business-messaging/whatsapp/direct-send/supported-message-types)
- La guía para socios genera el token de usuario del sistema con `whatsapp_business_management` y `whatsapp_business_messaging`, entre otros permisos. [Guía](https://developers.facebook.com/documentation/business-messaging/whatsapp/solution-providers/get-started-for-solution-partners)

**No confirmado en esta consulta:** verificación del negocio obligatoria para este caso, método de pago, límites vigentes, costos y soporte del campo `biz_opaque_callback_data` (por eso esa opción debe seguir apagada). Se deben revisar en la cuenta real del consultorio.

## 8. Variables de entorno necesarias

Solo nombres y valores por defecto públicos del código. No se consultó si están definidas.

| Variable | Uso | Secreta |
|---|---|---|
| `SONRISA_WHATSAPP_ACCESS_TOKEN` | Token de Meta | **Sí** |
| `SONRISA_META_APP_SECRET` | Firma del webhook | **Sí** |
| `SONRISA_META_WEBHOOK_VERIFY_TOKEN` | Verificación del webhook | **Sí** |
| `SONRISA_META_PHONE_NUMBER_ID` | Número emisor | No, pero no publicar |
| `SONRISA_META_WABA_ID` | Cuenta de WhatsApp | No, pero no publicar |
| `SONRISA_META_APP_ID` | Aplicación de Meta | No, pero no publicar |
| `SONRISA_META_GRAPH_API_VERSION` | Versión; por defecto v24.0 | No |
| `SONRISA_META_GRAPH_BASE_URL` | Dirección de Graph API | No |
| `SONRISA_WHATSAPP_REAL_SEND_ENABLED` | Envío real; por defecto `false` | No |
| `SONRISA_WHATSAPP_ALLOWED_RECIPIENTS` | Destinatarios de prueba; vacío significa nadie | Dato personal |
| `SONRISA_WHATSAPP_ALLOW_ANY_RECIPIENT` | Quita el límite de destinatarios; por defecto `false` | No |
| `SONRISA_WHATSAPP_CORRELATION_DATA_ENABLED` | Correlación adicional; por defecto `false` | No |

Además, `sonrisa.messaging.enabled` (por defecto `false`) enciende la tarea que planifica **y** envía. No existe un modo que solo planifique.

## 9. Pruebas existentes y cobertura identificada

| Conjunto | Resultado | Cuándo |
|---|---|---|
| Unitarias de mensajería sin base de datos | 14 de 14 aprobadas | **Ejecutadas hoy** |
| Interfaz completa, incluida la de WhatsApp | 1.094 de 1.094 aprobadas | **Ejecutadas hoy** |
| Integración de mensajería con PostgreSQL | 73 pruebas, 0 fallos | Informes del 2026-12-21; **no repetidas hoy** |
| Backend completo | 940 pruebas, 0 fallos, 2 errores y 20 omitidas | Documentado el 2026-12-21; no repetido |

Detalle de las 73: confirmación 24, Meta simulado 28, cola 12, seguridad 6, correlación 2 y configuración efectiva 1.

El código de mensajería no cambió desde el commit `2914a8b` (2026-12-21), pero sí cambió código compartido de seguridad e identidad (`bcf7484`, `9b33166`). **La suite de integración debe repetirse antes de continuar.** No se ejecutó ahora porque crea esquemas en PostgreSQL y esta actividad era de solo lectura.

**Casos cubiertos:** envío duplicado, trabajadores simultáneos, evento repetido, respuestas simultáneas, firma inválida, token inválido, límite de envíos, respuesta perdida, plantilla no aprobada, retiro de consentimiento, citas canceladas o movidas y permisos.

**Sin cobertura identificada:**

- Meta real, en cualquier sentido.
- Efecto en la solicitud de confirmación de un fallo informado por webhook. La prueba actual solo revisa el mensaje.
- Cierre del proceso después de que Meta acepta y antes de registrar. La prueba de recuperación simula un proceso detenido y comprueba que se reenvía.
- Error de base de datos al encolar durante la creación de una cita.
- Recorrido completo por navegador con backend y PostgreSQL reales.

## 10. Riesgos técnicos

Hallazgos por lectura de código. **No se reprodujeron**; cada corrección debe empezar con una prueba que demuestre el problema.

| ID | Prioridad | Riesgo | Evidencia |
|---|---|---|---|
| R-01 | Alta | Meta acepta el mensaje y después informa que no pudo entregarlo. El mensaje queda fallido, pero la solicitud sigue «Esperando respuesta» y el personal no recibe el aviso de «Sin contacto» hasta que venza | `WhatsAppWebhookService.failed()` no llama a `messageUnreachable()`, que sí usan el servicio y el despachador |
| R-02 | Alta | Mensaje duplicado si el proceso se detiene entre la aceptación de Meta y el registro: a los 10 minutos vuelve a la cola. Contradice la regla de no reenviar resultados inciertos | `MessagingRepository.releaseStuck()` pasa de `SENDING` a `PENDING` sin distinguir si hubo llamada |
| R-03 | Alta | Un error SQL al encolar puede impedir guardar la cita. El error se captura, pero PostgreSQL deja inválida la transacción compartida | `MessagingService.onAppointmentEvent()` se ejecuta en la transacción de la agenda, sin punto de guardado |
| R-04 | Alta | Si los botones se aprueban en Meta en orden inverso, «Rechazar» podría registrarse como confirmación | La sincronización no lee los componentes de la plantilla. Ya documentado como riesgo |
| R-05 | Media | Avisos atrasados: al reactivar el envío pueden salir mensajes antiguos sobre citas ya pasadas | `dueIds()` no comprueba la fecha de la cita; solo el recordatorio con botones revisa que su solicitud siga abierta |
| R-06 | Media | Un paciente sin teléfono visible en WhatsApp no puede confirmar ni darse de baja automáticamente | La respuesta se rechaza y queda auditada como `PHONE_UNVERIFIABLE`; la baja solo deja un registro técnico |
| R-07 | Media | Un aviso de reprogramación pendiente no se retira si la nueva cita se cancela antes del envío: el paciente recibiría ambos | `cancelPendingOfAppointment()` solo incluye recordatorio y aviso de creación |
| R-08 | Media | Cita creada dentro del plazo del recordatorio: puede recibir dos mensajes casi seguidos | Ya documentado; requiere definir una separación mínima |
| R-09 | Media | Publicar el equipo local expondría todo el backend | Debe exponerse únicamente la ruta del webhook |
| R-10 | Baja | El comentario de configuración que dice que solo existe el proveedor simulado está desactualizado | `application.properties` |

## 11. Propuesta de trabajo para finalizar WhatsApp

Cada etapa requiere autorización propia.

| Etapa | Trabajo | Depende de |
|---|---|---|
| 1. Decisiones | «Solicitar cambio», efecto de la respuesta sobre la cita, anticipación, horario, plazo, textos y avisos que se usarán | Consultorio |
| 2. Correcciones | R-01, R-02 y R-03 primero; después R-04, R-05 y R-07. Una prueba que falle antes de cada corrección | Autorización |
| 3. Funciones faltantes | Contacto manual con texto preparado, alertas y «Solicitar cambio» si se aprueba | Etapa 1 |
| 4. Regresión | Suite completa con PostgreSQL y recorrido con el proveedor simulado | Etapas 2 y 3 |
| 5. Preparación de Meta | Cuenta, número, credenciales, plantillas, versión de API y HTTPS | Consultorio, Meta e infraestructura |
| 6. Prueba real controlada | Paciente ficticio y un único destinatario autorizado. Confirmar, rechazar, fallo de entrega y BAJA; apagar al terminar | Etapas 4 y 5 |
| 7. Activación gradual | Pocos pacientes con autorización, revisión diaria y ampliación posterior | Etapa 6 |

Las etapas 1 y 5 pueden comenzar en paralelo: la aprobación de Meta no depende del código, aunque los textos y botones deben decidirse antes de crear las plantillas.

## 12. Criterios de aceptación para considerar WhatsApp terminado

- [ ] R-01, R-02 y R-03 corregidos, con pruebas de regresión.
- [ ] Decisión sobre «Solicitar cambio» y sobre el efecto de la respuesta, reflejada en la especificación.
- [ ] Suite completa del backend ejecutada con PostgreSQL, sin fallos nuevos.
- [ ] Plantillas aprobadas por Meta; texto, idioma, variables y orden de botones comprobados.
- [ ] Webhook HTTPS verificado, con el resto del backend no expuesto.
- [ ] Mensaje real recibido en un teléfono autorizado, con estados visibles en Sonrisa.
- [ ] «Confirmar» y «Rechazar» probados desde un teléfono real; un evento repetido no produce cambios.
- [ ] Un recordatorio por cita y horario; cancelar o reprogramar retira el anterior (CA-04).
- [ ] Sin autorización no se envía, y BAJA detiene los envíos siguientes (CA-06).
- [ ] Todo fallo de entrega es visible para el personal y ofrece contacto manual (RF-017, CA-06).
- [ ] Ningún mensaje contiene información clínica y ningún secreto aparece en pantalla, registros o repositorio.
- [ ] Procedimiento de apagado probado y documentado en el manual.

**Conclusión:** WhatsApp está **PARCIALMENTE IMPLEMENTADO** y su validación real está **BLOQUEADA POR DEPENDENCIA EXTERNA**. No debe presentarse como funcional hasta completar la etapa 6.

## 13. Correcciones aplicadas después de la auditoría (2026-12-25)

Cada corrección comenzó con una prueba que fallaba por el motivo descrito. Una revisión independiente del código encontró casos adicionales con avisos desordenados o simultáneos; también se reprodujeron y corrigieron.

| ID | Estado | Comportamiento actual | Pruebas |
|---|---|---|---|
| R-01 | Corregido | Un fallo informado después por Meta pasa la solicitud a «Sin contacto» una sola vez. No deshace una respuesta ya registrada y respeta otros mensajes vigentes. Si luego llega la entrega, la solicitud se reabre. Contempla avisos repetidos, desordenados y simultáneos | `ConfirmationFlowIntegrationTest` |
| R-02 | Corregido | Un envío a Meta interrumpido queda como «resultado incierto» y no se reenvía solo; el reintento manual exige confirmación. Se guarda el proveedor que realmente envió | `MetaCloudIntegrationTest` |
| R-03 | Corregido | Un error al encolar o retirar mensajes no impide crear, cancelar ni reprogramar la cita. Cada paso se deshace por separado mediante un punto de guardado | `MessagingOutboxIntegrationTest` |
| R-04 | Mitigado | Si el texto del botón no corresponde a su contenido, la respuesta se rechaza y se audita (`BUTTON_MISMATCH`) | `ConfirmationFlowIntegrationTest` |

**Resultado de las pruebas:** mensajería, 104 de 104 aprobadas con PostgreSQL y Meta simulado. Suite completa del backend: 1.022 pruebas, 0 fallos, 2 errores y 20 omitidas. Los 2 errores son anteriores a este trabajo: `ClinicalRecordNumberV17MigrationTest` necesita crear roles y el usuario de pruebas no tiene ese permiso.

**Cambio de infraestructura.** R-03 requirió sustituir el gestor de transacciones de JPA por el de JDBC en toda la aplicación (`shared/config/TransactionConfig`). El proyecto accede a los datos solo con JDBC y no tiene entidades JPA.

**Sigue pendiente:**

- R-04: la sincronización todavía no comprueba los botones de la plantilla aprobada. Si estuvieran invertidos, ninguna respuesta se registraría; la verificación manual previa sigue siendo obligatoria.
- R-03: el error de mensajería queda en el registro técnico; el personal no ve una alerta.
- R-02: si el paciente responde a un mensaje de resultado incierto, su respuesta no se puede asociar y se rechaza.
- La recuperación de envíos interrumpidos solo se ejecuta con las notificaciones activas, dentro del horario de envío y con el proveedor listo. Mientras tanto, el mensaje permanece «en envío».
- R-06 y R-08 a R-10, las funciones pendientes de la sección 6 y toda validación con Meta real.

**Actualización 2026-12-28.** R-05 corregido: un aviso de una cita que ya empezó queda bloqueado (APPOINTMENT_PAST). R-07 corregido: al cancelar la cita también se retira el aviso de reprogramación pendiente. Pruebas en MessagingOutboxIntegrationTest.
