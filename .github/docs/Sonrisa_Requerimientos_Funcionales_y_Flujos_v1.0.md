# SONRISA
## Sistema de gestión para consultorio odontológico

**Requerimientos funcionales y flujos definitivos**  
**Versión:** 1.0 — conversión Markdown del documento funcional aprobado como base de trabajo  
**Fecha del documento base:** 10 de diciembre de 2026  
**Mercado inicial:** Colombia  
**Modelo:** consultorio individual, un odontólogo principal y personal auxiliar con permisos limitados.

> Este documento define el comportamiento esperado del producto y sirve como fuente funcional para diseño, desarrollo y pruebas. No constituye certificación de cumplimiento normativo, habilitación de servicios de salud ni concepto jurídico. Los formatos clínicos y consentimientos deben ser revisados y aprobados por el odontólogo responsable y, cuando corresponda, por asesoría jurídica.

---

## 0. Primer cliente piloto: Salud & Estética Dental

Sonrisa es el nombre del software. **Salud & Estética Dental** es la marca del consultorio para el cual se desarrollará el primer piloto. La identidad comercial del cliente no debe confundirse con la marca del producto Sonrisa.

### 0.1 Identidad visual de referencia

- **Nombre comercial:** Salud & Estética Dental.
- **Eslogan visible:** “Tu sonrisa, nuestra pasión”.
- **Paleta de referencia:** negro, dorado y blanco. Los tonos exactos deben ajustarse a partir del archivo de marca original.
- **Estilo:** elegante, profesional y cálido.
- **Pieza de referencia:** afiche publicitario compartido por el cliente. El afiche completo no debe utilizarse como si fuera el logotipo de la aplicación. Se debe usar el emblema/logotipo aislado si existe un archivo de calidad suficiente; de lo contrario, solicitar al cliente un PNG transparente o SVG.
- **Teléfono visible en la pieza:** 310 477 6122. Verificar con el consultorio que este número sea el canal correcto de contacto y/o WhatsApp antes de configurarlo.
- **QR del afiche:** referencia comercial para agendamiento; verificar su destino y decidir si se mantiene, reemplaza o vincula al portal de citas.

### 0.2 Catálogo inicial de servicios

Precargar estos servicios como catálogo editable, no como diagnóstico ni como códigos clínicos:

1. Prótesis removibles.
2. Prótesis fija.
3. Resinas.
4. Aclaramiento dental.
5. Extracciones.
6. Limpiezas.

Cada servicio debe permitir configurar descripción, duración sugerida, precio de referencia, estado activo/inactivo y documentos/consentimientos asociados. El odontólogo debe validar las descripciones clínicas, precios, duración y documentos que aplican.

### 0.3 Aplicación de marca en la interfaz

- La consola administrativa puede utilizar negro y dorado en navegación, encabezados, botones principales e indicadores, manteniendo suficiente contraste.
- Los formularios clínicos, la historia clínica, las tablas y los documentos deben priorizar fondos claros y alta legibilidad; no sacrificar usabilidad por el estilo del afiche.
- El portal del paciente debe conservar una experiencia limpia, confiable y fácil de utilizar desde celular.
- Los colores, el nombre comercial, el logo, el teléfono, la dirección y los datos del profesional deben ser configurables, no estar dispersos como constantes en el código.
- La arquitectura debe permitir cambiar la marca del consultorio sin modificar las reglas funcionales de Sonrisa.

---

## 1. Control del documento y decisiones confirmadas

| Campo | Definición |
|---|---|
| Producto | Sonrisa – Gestión odontológica |
| Documento | Requerimientos funcionales y flujos definitivos |
| Versión / estado | 1.0 – Base definida para iniciar diseño técnico |
| Fecha base | 10 de diciembre de 2026 |
| Mercado objetivo inicial | Colombia |
| Modelo operativo | Un consultorio, un odontólogo principal; personal auxiliar con permisos limitados |
| Canales | Aplicación web adaptable, portal del paciente y WhatsApp Business Platform |
| Fuente de partida | Demo web compartido por el solicitante; prototipo visual, no sistema productivo |

| Decisión | Valor acordado |
|---|---|
| Tipo de consultorio | Individual (single). No multi-sede en la primera versión. |
| Firma de documentos | Presencial en tableta/celular del consultorio y remota desde el celular del paciente. |
| WhatsApp | Automático, con recordatorios y respuesta de confirmación/reprogramación. |
| Historia clínica | Completa: anamnesis, antecedentes, examen, odontograma, diagnósticos, plan, procedimientos y evolución. |
| Experiencia móvil | Interfaz adaptable para escritorio, tableta y celular; portal ligero para pacientes. |

---

## 2. Resumen ejecutivo y visión del producto

Sonrisa será una aplicación web para administrar la operación de un consultorio odontológico individual y acompañar el recorrido del paciente desde el registro y la cita hasta la atención clínica, las autorizaciones, la firma, los pagos y el seguimiento.

El sistema tendrá dos espacios relacionados:

1. **Consola del consultorio:** agenda, pacientes, historia clínica, odontograma, tratamientos, biblioteca documental, firmas, pagos, gastos, reportes y configuración.
2. **Portal del paciente:** acceso mediante enlace privado para consultar información puntual de la cita, leer documentos, aceptar y firmar consentimientos, y descargar sus copias cuando corresponda.

El portal no expondrá historia clínica completa ni datos financieros sensibles por defecto. WhatsApp se utilizará para avisos de cita y enlaces seguros; no para enviar diagnósticos, fotografías clínicas, resultados ni información de salud.

### 2.1 Principios de diseño

- La ficha del paciente será el punto central de consulta de su información administrativa y clínica.
- La historia clínica se registrará cronológicamente; las correcciones se harán mediante aclaraciones o adendas trazables, no mediante sobrescritura silenciosa.
- Los documentos firmados serán inmutables. Las nuevas versiones de una plantilla no modificarán documentos históricos.
- Los datos clínicos tendrán acceso restringido por rol y quedarán auditados.
- Los flujos esenciales funcionarán en celular, tableta y computador.
- Las integraciones externas tendrán reintentos, idempotencia, registro de errores y una alternativa manual para continuidad operativa.
- El producto no formulará diagnósticos ni reemplazará el criterio profesional del odontólogo.

---

## 3. Objetivos, alcance y exclusiones

### 3.1 Objetivos de la primera versión

- Centralizar pacientes y citas evitando registros duplicados.
- Mantener una historia clínica odontológica longitudinal, clara, fechada y atribuible al profesional.
- Registrar odontograma, diagnósticos, planes de tratamiento, procedimientos realizados y evolución.
- Gestionar consentimientos y autorizaciones desde plantillas versionadas o documentos cargados.
- Permitir firma electrónica presencial y remota con evidencia verificable.
- Automatizar recordatorios de citas por WhatsApp y registrar respuestas de confirmación o solicitud de cambio.
- Controlar tratamientos, cuentas, abonos, pagos, ingresos y gastos básicos.
- Proteger la información sensible y permitir auditoría, respaldos y recuperación.

### 3.2 Incluido en el alcance

| Área | Incluye en v1.0 |
|---|---|
| Consultorio y usuarios | Datos del consultorio, un odontólogo principal, usuarios administrativos/auxiliares y permisos. |
| Pacientes | Identificación, contacto, responsable, datos básicos, preferencias y consentimientos. |
| Agenda | Vista diaria/semanal/mensual, creación, reprogramación, cancelación y estados. |
| Historia clínica | Anamnesis, antecedentes, alergias, medicamentos, examen, odontograma, diagnóstico, plan, evolución y anexos. |
| Tratamientos | Planes, procedimientos, sesiones, valores y estado de avance. |
| Documentos | Biblioteca, versiones, asociación por procedimiento y tipo de consentimiento, generación PDF, firma y archivo. |
| Portal | Enlaces temporales, lectura, aceptación, firma remota y descarga de copia. |
| WhatsApp | Plantillas para recordatorios, respuesta interactiva, webhook y estado de entrega. |
| Finanzas | Cargos por tratamiento, abonos, pagos, saldo de paciente, ingresos y gastos básicos. |
| Reportes | Agenda, pacientes, tratamientos pendientes, documentos pendientes, saldos e ingresos/gastos. |

### 3.3 Fuera de alcance inicial

- Múltiples sedes, múltiples odontólogos con agendas independientes o franquicias.
- App nativa publicada en tiendas; se construirá una aplicación web responsive/PWA si aporta valor.
- Radiología digital, conexión directa con equipos o análisis automatizado de imágenes.
- Diagnóstico asistido por inteligencia artificial o recomendación automática de tratamientos.
- Facturación electrónica DIAN, nómina, contabilidad completa o integración con software contable.
- Facturación y radicación de cuentas a EPS/aseguradores, RIPS, autorizaciones de asegurador o cartera institucional, salvo que el modelo operativo lo requiera y se apruebe como alcance adicional.
- Interoperabilidad clínica externa o envío/recepción automática de resúmenes clínicos hasta validar obligaciones y perfiles de aplicación.
- Firma digital certificada con entidad de certificación como requisito inicial; se implementará un mecanismo de firma electrónica confiable, sujeto a validación jurídica.

> La exclusión de una integración en la primera versión no significa que el consultorio esté exento de una obligación normativa. Antes de producción se debe revisar el tipo de prestador, servicios inscritos/habilitados y la aplicabilidad de RDA/IHCE y demás reportes vigentes.

---

## 4. Actores, perfiles y permisos

El consultorio es individual, pero no se asumirá que todas las personas necesitan el mismo acceso. Deben existir cuentas nominativas; no se recomienda compartir usuario y contraseña.

| Perfil | Permisos principales | Restricciones |
|---|---|---|
| Administrador del consultorio | Configurar consultorio, usuarios, roles, servicios, precios, plantillas, agenda, pagos, reportes y conexión WhatsApp. | No puede borrar o alterar documentos clínicos firmados ni ocultar eventos de auditoría. |
| Odontólogo principal | Acceso a historia clínica, anamnesis, odontograma, diagnóstico, plan, evolución, procedimientos, órdenes y documentos clínicos. Puede firmar registros propios. | No puede editar retroactivamente una evolución cerrada sin adenda trazable. |
| Auxiliar / recepción | Pacientes administrativos, agenda, check-in, estado de confirmación, comunicación y pagos según permiso. Puede cargar archivos administrativos. | Sin acceso a notas clínicas detalladas, diagnóstico, imágenes clínicas o historia completa salvo autorización explícita y necesidad funcional. |
| Paciente / representante | Accede a enlaces temporales para revisar y firmar documentos y consultar datos concretos de su cita. | No accede al panel interno ni a la historia clínica completa mediante un enlace de firma. |

### 4.1 Principio de mínimo privilegio

Cada endpoint y archivo debe validar autorización en el servidor. Ocultar botones en la interfaz no se considera control de seguridad. Las acciones sensibles requerirán usuario autenticado, permiso explícito y registro de auditoría.

---

## 5. Módulos funcionales

| Módulo | Responsabilidad | Resultado esperado |
|---|---|---|
| Dashboard | Resumen diario y alertas operativas. | Citas de hoy, pendientes de confirmar, documentos por firmar, tratamientos activos y saldos. |
| Agenda | Administrar disponibilidad y citas. | Agenda confiable con recordatorios y estados. |
| Pacientes | Crear y mantener datos de contacto y expediente. | Ficha única sin duplicados. |
| Historia clínica | Registrar la atención odontológica longitudinal. | Registro clínico completo y trazable. |
| Odontograma | Representar estado dental y procedimientos por pieza/superficie. | Visualización interactiva y registro histórico. |
| Tratamientos | Planificar y controlar procedimientos y sesiones. | Presupuesto, autorizaciones, avance y saldo. |
| Documentos y firma | Versionar, asociar, firmar y conservar autorizaciones. | PDF final con evidencia y acceso controlado. |
| Portal del paciente | Habilitar lectura y firma remota. | Experiencia simple desde celular sin instalar app. |
| WhatsApp | Enviar recordatorios y procesar respuestas. | Menos inasistencias y agenda actualizada. |
| Finanzas | Control básico de pagos y gastos. | Saldo por paciente y resumen financiero. |
| Configuración | Administrar servicios, precios, horarios, plantillas y usuarios. | Reglas del consultorio configurables. |
| Auditoría | Registrar accesos y acciones críticas. | Trazabilidad y soporte ante incidentes. |

---

## 6. Requerimientos funcionales detallados

Los requisitos identificados con RF son verificables y deberán convertirse en tareas de desarrollo y casos de prueba. Prioridades: **P0** = indispensable para producción; **P1** = importante para la primera versión; **P2** = mejora posterior.

| ID | Área | Requerimiento | Prioridad |
|---|---|---|---|
| RF-001 | Autenticación | El sistema debe permitir inicio/cierre de sesión y recuperación segura de acceso. | P0 |
| RF-002 | Usuarios y roles | El administrador debe crear, desactivar y asignar roles a usuarios nominativos. | P0 |
| RF-003 | Permisos | El backend debe aplicar permisos por módulo y acción. | P0 |
| RF-004 | Configuración del consultorio | Registrar nombre comercial, datos de contacto, dirección, horario, zona horaria y datos del profesional principal. | P0 |
| RF-005 | Servicios | Crear servicios/procedimientos con descripción, duración sugerida, precio de referencia y estado activo. | P0 |
| RF-006 | Pacientes | Crear, consultar, actualizar y desactivar fichas administrativas sin eliminar la historia clínica. | P0 |
| RF-007 | Identificación única | Validar documento y advertir posibles duplicados; permitir excepciones justificadas. | P0 |
| RF-008 | Responsables | Registrar acudiente/representante, parentesco, documento y contactos cuando aplique. | P0 |
| RF-009 | Consentimiento de datos | Registrar versión, fecha, canal, responsable y evidencia de autorización de tratamiento de datos cuando corresponda. | P0 |
| RF-010 | Preferencias de comunicación | Registrar autorización/preferencia para WhatsApp, teléfono y correo, junto con retiro u oposición. | P0 |
| RF-011 | Agenda | Crear cita asociada a paciente, servicio/motivo, fecha, hora, duración y observaciones administrativas. | P0 |
| RF-012 | Disponibilidad | Evitar cruces de citas del odontólogo y advertir conflictos de horario. | P0 |
| RF-013 | Estados de cita | Gestionar estados: programada, pendiente de confirmación, confirmada, en recepción, en atención, completada, cancelada y no asistió. | P0 |
| RF-014 | Reprogramación | Mantener trazabilidad de fecha/hora anterior, nueva fecha/hora y motivo. | P0 |
| RF-015 | Recordatorio | Programar recordatorio automático configurable; valor inicial propuesto: 24 horas antes. | P0 |
| RF-016 | Respuesta WhatsApp | Procesar confirmación, cancelación o solicitud de cambio desde respuesta/botón y actualizar la cita según reglas. | P0 |
| RF-017 | Fallos de mensajería | Registrar fallo, reintentar según política y mostrar alerta para contacto manual. | P0 |
| RF-018 | Check-in | Registrar llegada del paciente y hora de recepción. | P1 |
| RF-019 | Apertura historia | Crear expediente al primer contacto clínico y asociarlo al identificador del paciente. | P0 |
| RF-020 | Anamnesis | Registrar motivo de consulta, enfermedad actual, antecedentes médicos/odontológicos y hábitos relevantes. | P0 |
| RF-021 | Alergias y medicamentos | Registrar alergias, reacciones, medicamentos actuales, dosis referida y observaciones. | P0 |
| RF-022 | Antecedentes de riesgo | Registrar condiciones sistémicas, antecedentes quirúrgicos, familiares y otros factores definidos por el profesional. | P0 |
| RF-023 | Examen clínico | Registrar examen extraoral/intraoral, hallazgos, signos relevantes y observaciones. | P0 |
| RF-024 | Odontograma | Mostrar dentición adulta/temporal, piezas y superficies; registrar condiciones y procedimientos por pieza. | P0 |
| RF-025 | Codificación odontograma | Usar sistema de nomenclatura configurable; FDI se propone como valor inicial sujeto a validación del odontólogo. | P0 |
| RF-026 | Diagnóstico | Registrar diagnóstico y hallazgos clínicos con autor y fecha. No generar diagnóstico automático. | P0 |
| RF-027 | Plan de tratamiento | Crear plan con procedimientos, objetivos, alternativas, riesgos, sesiones, valor y estado. | P0 |
| RF-028 | Evolución | Crear notas por atención con fecha, hora, profesional, procedimiento, hallazgos, indicaciones y plan de seguimiento. | P0 |
| RF-029 | Adendas | Permitir aclarar/corregir registros cerrados mediante adenda enlazada al registro original, conservando ambos. | P0 |
| RF-030 | Anexos clínicos | Adjuntar imágenes, radiografías, documentos y resultados con tipo, fecha, autor y acceso restringido. | P1 |
| RF-031 | Catálogo documental | Crear categorías y cargar formatos PDF/plantillas. | P0 |
| RF-032 | Versiones de formato | Publicar nuevas versiones sin modificar plantillas/documentos previamente usados. | P0 |
| RF-033 | Asociación a tratamientos | Asociar documentos requeridos a uno o varios procedimientos o escenarios clínicos. | P0 |
| RF-034 | Generación PDF | Combinar plantilla aprobada con datos del paciente, procedimiento y consultorio cuando corresponda. | P0 |
| RF-035 | Firma presencial | Permitir leer y firmar el documento desde tableta/celular en el consultorio. | P0 |
| RF-036 | Firma remota | Generar enlace temporal de un solo uso o uso controlado para verificación, lectura y firma desde móvil. | P0 |
| RF-037 | Verificación firmante | Aplicar verificación de identidad apropiada al riesgo, por ejemplo OTP a contacto previamente registrado y validación de identidad. | P0 |
| RF-038 | Evidencia firma | Conservar versión, hash del documento, identidad declarada/verificada, fecha/hora, método, aceptación, evento de firma y datos técnicos pertinentes. | P0 |
| RF-039 | Copia paciente | Permitir entregar/descargar una copia del documento firmado por canal seguro. | P1 |
| RF-040 | Menores | Permitir firma del representante legal/acudiente y registrar parentesco, capacidad de representación y asentimiento del menor cuando corresponda. | P0 |
| RF-041 | Tratamientos ejecutados | Relacionar procedimientos efectivamente realizados con evolución y odontograma. | P0 |
| RF-042 | Pagos y saldos | Registrar cargos, abonos, método, fecha, referencia y saldo pendiente por paciente/tratamiento. | P1 |
| RF-043 | Gastos | Registrar gastos del consultorio por categoría, fecha y valor. | P2 |
| RF-044 | Reportes | Consultar agenda, pendientes, documentos, tratamientos, saldos e indicadores básicos. | P1 |
| RF-045 | Auditoría | Registrar inicios de sesión, consultas sensibles, creación/edición, firmas, descargas y cambios de permisos. | P0 |
| RF-046 | Conservación | Aplicar política de retención de historia clínica y bloqueo de eliminación mientras existan obligaciones de conservación. | P0 |
| RF-047 | Exportación | Generar copia organizada de expediente/documentos para atención de solicitudes autorizadas. | P1 |
| RF-048 | Respaldo | Automatizar backups y probar restauración periódica. | P0 |
| RF-049 | Responsive | Permitir operación usable en anchos móviles, tabletas y escritorio. | P0 |
| RF-050 | Accesibilidad básica | Usar etiquetas claras, foco visible, contraste adecuado, controles táctiles y mensajes de validación. | P1 |

---

## 7. Flujos definitivos del consultorio

Los siguientes flujos representan la operación objetivo. Las decisiones clínicas las toma el odontólogo; el sistema organiza, registra y conserva la información.

### FL-01. Registro y apertura de paciente

| Paso | Actor | Acción / resultado |
|---:|---|---|
| 1 | Recepción / odontólogo | Busca por tipo y número de documento; el sistema advierte coincidencias antes de crear un registro nuevo. |
| 2 | Recepción / odontólogo | Registra nombres, apellidos, identificación, nacimiento, sexo/género si se requiere, contacto, dirección y datos administrativos mínimos. |
| 3 | Recepción / odontólogo | Si es menor o requiere representante, registra responsable, documento, parentesco y contacto. |
| 4 | Paciente / responsable | Recibe información de privacidad y registra aceptación/rechazo de las finalidades y canales que correspondan. |
| 5 | Sistema | Guarda evidencia de consentimiento de datos y preferencias de comunicación como registros separados. |
| 6 | Sistema | Crea ficha y, cuando ocurre la primera atención clínica, abre el expediente clínico asociado. |
| 7 | Recepción | Puede programar una cita; el odontólogo completa los datos clínicos en la consulta. |

### FL-02. Programación y confirmación de cita por WhatsApp

| Paso | Actor / sistema | Acción / resultado |
|---:|---|---|
| 1 | Recepción | Selecciona paciente, servicio/motivo, fecha, hora y duración. El sistema valida disponibilidad. |
| 2 | Sistema | Crea la cita como programada/pendiente de confirmación y genera evento de recordatorio. |
| 3 | Sistema | Al llegar la fecha configurada (24 h por defecto), valida que la cita no esté cancelada/reprogramada y que exista permiso de comunicación. |
| 4 | WhatsApp Cloud API | Envía plantilla de utilidad aprobada con nombre, fecha, hora y botones: Confirmar / Solicitar cambio / Cancelar (según aprobación y soporte). |
| 5 | Meta webhook | Recibe respuesta y estados de envío/entrega/lectura cuando estén disponibles. |
| 6 | Sistema | Si confirma, actualiza a confirmada. Si solicita cambio, crea tarea de contacto o muestra opciones de horarios aprobados. Si cancela, cancela la cita. |
| 7 | Recepción | Ve pendientes, fallos o ausencia de respuesta y realiza contacto manual cuando aplique. |

### FL-03. Recepción y comienzo de consulta

1. Recepción identifica al paciente y verifica datos de contacto/responsable.
2. Registra llegada (check-in), hora y estado de cita.
3. El odontólogo abre la ficha y revisa alertas clínicas, alergias, medicamentos y antecedentes.
4. Si hay información pendiente, actualiza anamnesis con el paciente antes de iniciar el procedimiento.
5. El odontólogo inicia la atención; el sistema marca la cita en atención.

### FL-04. Valoración clínica completa

1. El odontólogo registra motivo de consulta y enfermedad actual.
2. Diligencia antecedentes médicos, quirúrgicos, odontológicos, familiares, medicamentos, alergias y hábitos relevantes.
3. Registra examen extraoral/intraoral y hallazgos.
4. Actualiza odontograma por pieza y superficie; identifica hallazgos y estado previo.
5. Registra diagnóstico clínico y observaciones.
6. Guarda el registro con fecha/hora y autor. Si requiere corregirlo luego de cerrar, utiliza adenda.

### FL-05. Plan de tratamiento y documentos requeridos

1. El odontólogo crea uno o más planes/procedimientos y registra objetivos, alternativas, riesgos relevantes, sesiones y costos.
2. El sistema consulta la matriz procedimiento-documento y lista los consentimientos/autorizaciones que aplican.
3. El odontólogo personaliza la explicación clínica y confirma que el documento refleja el caso concreto.
4. El sistema genera el documento con datos y versión del formato; queda en estado pendiente de firma.
5. No se debe interpretar que un documento genérico sustituye la explicación individual ni el juicio profesional.

### FL-06. Firma presencial

1. El odontólogo/auxiliar autorizado abre el documento pendiente en modo firma.
2. El paciente o representante confirma identidad mediante el procedimiento presencial definido por el consultorio.
3. El paciente revisa el documento completo en pantalla; puede solicitar aclaraciones antes de continuar.
4. Marca la aceptación y firma con dedo o lápiz táctil; se registra el método de verificación y el contexto de la firma.
5. El sistema genera PDF final, calcula hash, registra fecha/hora y usuario testigo/profesional, y bloquea la edición.
6. La copia se ofrece al paciente por descarga segura o envío autorizado.

### FL-07. Firma remota desde celular

1. El sistema genera URL aleatoria, de corta vigencia y asociada a un solo documento, paciente y destinatario.
2. Se envía el enlace por canal aprobado; nunca se incluyen datos clínicos en el texto del mensaje.
3. El paciente abre el enlace HTTPS y verifica su identidad mediante OTP al contacto previamente registrado u otro mecanismo aprobado.
4. El portal muestra identidad del consultorio, paciente, tipo y versión del documento; el paciente puede leerlo completo.
5. El paciente acepta expresamente, firma en pantalla y confirma el envío.
6. El servidor valida token, OTP, vigencia, versión y estado; finaliza una sola vez y evita doble firma concurrente.
7. El sistema crea PDF firmado y evidencia, invalida el enlace y actualiza la ficha clínica.
8. Si el enlace expira o falla la autenticación, no se firma; se solicita nuevo enlace o firma presencial.

### FL-08. Atención, procedimiento y evolución

1. El odontólogo abre la atención y confirma los procedimientos autorizados y pendientes.
2. Registra el procedimiento realmente realizado, pieza/superficie, materiales o detalles pertinentes, anestesia si aplica y hallazgos.
3. Registra evolución, indicaciones, recomendaciones, signos de alarma y plan de seguimiento.
4. Actualiza odontograma y tratamiento solo con acciones efectivamente realizadas.
5. Cierra la nota clínica con fecha/hora y autor; cambios posteriores se documentan como adenda.
6. Se agenda próxima sesión/control si corresponde.

### FL-09. Pagos, abonos y cierre administrativo

1. El sistema calcula el valor acordado del plan/procedimiento y el saldo.
2. Recepción registra pago/abono con fecha, valor, método y referencia.
3. El sistema calcula saldo pendiente y emite recibo interno/comprobante no fiscal cuando corresponda.
4. Los gastos se registran separadamente de la historia clínica.
5. Los reportes resumen ingresos y saldos; no sustituyen contabilidad ni factura electrónica DIAN.

### FL-10. Solicitud de copia o corrección

1. Paciente o representante presenta solicitud por canal definido.
2. El personal verifica identidad y legitimación antes de entregar información clínica.
3. El sistema registra solicitud, responsable, fecha, documentos entregados y medio seguro.
4. Si se detecta un error clínico/documental, el odontólogo evalúa y crea adenda sin eliminar el original.

---

## 8. Estados y reglas de negocio

### 8.1 Estados de cita

| Estado | Significado | Transiciones permitidas (resumen) |
|---|---|---|
| PROGRAMADA | Cita creada y todavía no enviada a confirmación. | PENDIENTE_CONFIRMACION, CANCELADA |
| PENDIENTE_CONFIRMACION | Se envió o debe enviarse recordatorio. | CONFIRMADA, CANCELADA, REPROGRAMADA |
| CONFIRMADA | Paciente confirmó. | EN_RECEPCION, CANCELADA, REPROGRAMADA, NO_ASISTIO |
| EN_RECEPCION | Paciente llegó. | EN_ATENCION, CANCELADA excepcional con motivo |
| EN_ATENCION | Consulta en curso. | COMPLETADA |
| COMPLETADA | Atención cerrada. | No reabrir sin permiso y motivo; crear corrección trazable. |
| CANCELADA | Cita cancelada. | Nueva cita separada para reprogramar. |
| REPROGRAMADA | La cita anterior queda cerrada y enlazada a una nueva. | Nueva cita sigue su propio ciclo. |
| NO_ASISTIO | El paciente no llegó dentro de la política definida. | Nueva cita separada. |

### 8.2 Estados de documentos

| Estado | Regla |
|---|---|
| BORRADOR | Documento en preparación; no se muestra para firma. |
| PENDIENTE_FIRMA | Documento emitido, congelado y asociado a paciente/procedimiento. |
| ENVIADO | Enlace entregado al canal; el envío no prueba lectura. |
| VISTO | Portal registró acceso; no equivale a aceptación. |
| FIRMADO | Aceptación y firma completadas; PDF y evidencia inmutables. |
| RECHAZADO | Paciente no acepta; se conserva la evidencia del rechazo. |
| EXPIRADO | Enlace expiró sin firma; requiere nueva emisión. |
| ANULADO | Anulado por motivo, usuario y trazabilidad; no se elimina. |

### 8.3 Reglas críticas

- No se puede iniciar un procedimiento que requiera consentimiento sin verificar que exista el documento correspondiente firmado, salvo excepción documentada por el profesional cuando legal y clínicamente proceda.
- Una cita solo genera un recordatorio vigente; al reprogramar o cancelar se invalida el evento anterior.
- Los webhooks pueden repetirse: cada evento entrante debe procesarse idempotentemente.
- La respuesta de WhatsApp no debe cambiar una cita ya completada ni sobrescribir una cancelación posterior sin una regla explícita.
- No se envía información de salud por WhatsApp; solo información mínima de agenda y enlaces protegidos.
- La firma debe quedar vinculada al PDF exacto. Una modificación posterior crea un nuevo documento y exige nueva aceptación cuando aplique.
- Los documentos firmados y las notas clínicas no se borran desde la interfaz ordinaria.
- La historia clínica debe identificar autor, fecha y hora de cada registro; la zona horaria de la sede se configura explícitamente (por defecto `America/Bogota`).
- La identidad de menores y sus representantes debe verificarse y quedar relacionada con el acto de firma.
- La ausencia de respuesta al recordatorio no equivale a confirmación.

---

## 9. Modelo de información propuesto

El siguiente modelo conceptual sirve como punto de partida para el diseño relacional. Los nombres finales de tablas y campos se definen durante el diseño técnico.

| Entidad | Datos / relaciones principales |
|---|---|
| Clinic | Identidad del consultorio, dirección, horarios, zona horaria y configuración. |
| User / Role / Permission | Cuenta nominativa, estado, rol y permisos granulares. |
| DentalProfessional | Datos del odontólogo principal y registros profesionales que deban mostrarse. |
| Patient | Identificación, datos personales, contacto y estado. |
| PatientRepresentative | Responsable, parentesco, documento, contacto y vigencia de representación. |
| PrivacyConsent | Finalidad, texto/versión, canal, fecha, estado y evidencia. |
| CommunicationPreference | Canal, opt-in/out, fecha, fuente y prueba. |
| Appointment | Paciente, fecha/hora, duración, motivo/servicio, estado, notas administrativas. |
| AppointmentEvent | Historial de cambios, cancelaciones, reprogramaciones y actor. |
| Message / WebhookEvent | Canal, plantilla, id externo, estado, payload minimizado, fecha, reintento e idempotencia. |
| ClinicalRecord | Identificador del expediente clínico, paciente y estado. |
| ClinicalEncounter | Atención/consulta, fecha, profesional, motivo, notas y estado. |
| Anamnesis / Allergy / Medication | Antecedentes y alertas clínicas asociadas al paciente/atención. |
| ClinicalFinding / Diagnosis | Hallazgos y diagnósticos consignados por el profesional. |
| Odontogram / ToothFinding | Versión del odontograma, pieza, superficie, condición y fecha. |
| TreatmentPlan / TreatmentItem | Plan, procedimiento, secuencia, sesiones, costo, estado y autorizaciones. |
| DocumentTemplate / TemplateVersion | Tipo, archivo base, versión, vigencia, variables y asociación a procedimientos. |
| PatientDocument | Documento específico del paciente, plantilla/versión, PDF y estado. |
| SignatureEvidence | Firmante, método de verificación, aceptación, timestamps, hash y metadata relevante. |
| Payment / Expense | Movimientos financieros, método, referencia, cuenta/tratamiento y usuario. |
| AuditEvent | Usuario, acción, recurso, fecha/hora, resultado y contexto de seguridad. |
| StoredFile | Referencia privada al almacenamiento, tipo MIME, tamaño, checksum y controles. |

### 9.1 Decisiones de modelado

- Usar identificadores internos no secuenciales expuestos al público; la identificación del paciente no debe usarse como ID de URL.
- Guardar fechas en formato consistente y registrar instantes en UTC, presentando al usuario en `America/Bogota`.
- Mantener un registro histórico de estados y cambios sensibles.
- No guardar binarios clínicos directamente en tablas relacionales: usar almacenamiento privado de objetos y metadatos/controles en base de datos.
- Guardar el hash criptográfico del archivo final firmado y de la versión usada.
- Preparar el esquema para una futura expansión comercial, pero no introducir multi-tenancy complejo ni sedes múltiples en el MVP.

---

## 10. Requerimientos no funcionales

| ID | Categoría | Requisito |
|---|---|---|
| RNF-01 | Seguridad | HTTPS obligatorio; secretos fuera del repositorio; cifrado en tránsito y cifrado del almacenamiento/backups cuando el proveedor lo soporte. |
| RNF-02 | Autorización | RBAC aplicado en backend; denegación por defecto; sesiones y tokens con expiración. |
| RNF-03 | Auditoría | Registro resistente a manipulación para accesos y operaciones sensibles; acceso a logs restringido. |
| RNF-04 | Privacidad | Minimización de datos, finalidades explícitas, retención, consulta/copia y mecanismos de atención de derechos. |
| RNF-05 | Disponibilidad | Meta inicial de disponibilidad mensual 99.5%, excluyendo mantenimientos anunciados y fallos de terceros; validar infraestructura/costos. |
| RNF-06 | Rendimiento | 95% de operaciones de consulta habituales en menos de 2 s en condiciones objetivo; generación de PDF puede ser más lenta con indicador de progreso. |
| RNF-07 | Responsive | Compatibilidad de uso desde 360 px de ancho; sin desplazamiento horizontal en formularios de uso cotidiano. |
| RNF-08 | Accesibilidad | Etiquetas, contraste, foco visible, mensajes de error claros y controles táctiles cómodos. |
| RNF-09 | Respaldo | Backup automático diario como mínimo; retención y ubicación definidas; restauración de prueba trimestral como punto de partida. |
| RNF-10 | Recuperación | Objetivo inicial RPO 24 h y RTO 8 h, sujeto a infraestructura/costos y revisión del responsable del consultorio. |
| RNF-11 | Integridad | Transacciones para pagos, firma, cierre clínico y cambios de cita; idempotencia en webhooks y operaciones repetibles. |
| RNF-12 | Compatibilidad | Versiones recientes de Chrome, Edge, Firefox y Safari móvil; pruebas específicas en Android/iOS. |
| RNF-13 | Mantenibilidad | API documentada, migraciones versionadas, pruebas automatizadas y entornos separados. |
| RNF-14 | Observabilidad | Logs estructurados, métricas de errores, monitoreo de tareas programadas, backups y webhooks. |

---

## 11. Privacidad, firma y conservación

Sonrisa procesará información personal y datos de salud. La implementación debe incorporar seguridad y privacidad desde el diseño y validación con el responsable del consultorio. Esta sección identifica requisitos de producto derivados de fuentes generales consultadas; su aplicación concreta debe ser confirmada por asesoría competente.

### 11.1 Historia clínica y archivo

- La historia clínica es reservada y su contenido debe estar limitado a usuarios autorizados y a los casos legalmente permitidos.
- El registro clínico debe ser integral, secuencial, claro y atribuible al responsable. Las notas incluirán fecha/hora, autor y firma o mecanismo equivalente admitido.
- Como regla de diseño, se tomará el plazo mínimo de conservación de 15 años desde la última atención citado por la Resolución 839 de 2017 (5 años en archivo de gestión y 10 en archivo central), sujeto a revisión de normas posteriores y supuestos especiales.
- El sistema no permitirá una eliminación ordinaria de historias clínicas ni documentos integrantes del expediente. Debe contemplar retención legal, entrega al paciente y disposición final controlada cuando proceda.
- La estrategia de continuidad y cierre del consultorio deberá documentar cómo se transfiere la custodia de expedientes y se garantiza el acceso durante el periodo aplicable.

### 11.2 Datos personales y datos sensibles

- Distinguir consentimiento de atención, consentimiento informado del procedimiento, autorización de tratamiento de datos y autorización/preferencia de comunicaciones.
- Informar finalidades, responsable, derechos del titular y canales de contacto; conservar evidencia de la autorización cuando sea requerida.
- Los datos de salud y los datos biométricos son sensibles en el régimen de protección de datos; evitar capturar biometría que no sea necesaria.
- Limitar el acceso por rol; no utilizar datos clínicos en analítica, marketing o entrenamiento de modelos sin base legal y autorización aplicable.
- Permitir registrar solicitudes de consulta, actualización, corrección y demás derechos del titular y dar seguimiento a su atención.
- El proveedor de hosting, mensajería y almacenamiento debe quedar cubierto contractualmente para tratamiento, confidencialidad, ubicación y seguridad de datos.

### 11.3 Firma electrónica

- El producto debe soportar un método de firma electrónica confiable y apropiado para la finalidad del documento. El trazo de firma en pantalla será solo un componente de la evidencia, no el único control de identidad o integridad.
- Identificar al firmante y establecer si actúa por sí mismo o como representante.
- Presentar el contenido íntegro del documento antes de aceptar.
- Registrar acción afirmativa y voluntad de firmar, no casillas marcadas previamente.
- Vincular la firma al documento exacto, su versión y un hash criptográfico.
- Conservar fecha/hora, método de autenticación, eventos de visualización/aceptación, resultado, profesional y testigo si aplica.
- Proteger el enlace remoto con token impredecible, expiración, un uso o control de repetición, OTP y limitación de intentos.
- No afirmar que la solución equivale a una firma digital certificada. La suficiencia jurídica y el nivel de aseguramiento se validarán antes de producción.

### 11.4 Revisión normativa previa a producción

| Tema | Referencia consultada | Acción para Sonrisa |
|---|---|---|
| Manejo de historia clínica | Resolución 1995 de 1999 y Resolución 839 de 2017. | Validar contenido, reserva, trazabilidad, custodia, conservación y entrega. |
| Habilitación | Resolución 3100 de 2019 y modificaciones vigentes. | Confirmar datos del prestador, servicios habilitados y registros mínimos que apliquen al consultorio. |
| Datos personales | Ley 1581 de 2012 y reglamentación aplicable. | Validar política de tratamiento, autorizaciones, encargado/responsable, derechos y contratos de terceros. |
| Firma electrónica | Ley 527 de 1999 y Decreto 2364 de 2012. | Revisar mecanismo, acuerdo, autenticación, integridad y suficiencia para cada clase de consentimiento. |
| Interoperabilidad IHCE/RDA | Resolución 866 de 2021; Resolución 1888 de 2025 y Resolución 1799 de 2026 listadas por MinSalud. | Emitir concepto de aplicabilidad para el tipo de prestador/servicio antes de fijar una integración o declarar exclusión. |

La aplicabilidad exacta de la normativa depende del prestador, servicio, modalidad y cambios normativos. Se requiere revisión profesional/jurídica previa al despliegue con pacientes reales.

---

## 12. Integración automática de WhatsApp

### 12.1 Alcance funcional

- Conectar mediante WhatsApp Business Platform Cloud API oficial o proveedor oficial autorizado.
- Administrar configuración, número, credenciales y estado de conexión desde un área segura; secretos solo en backend/secret manager.
- Enviar recordatorios de utilidad con plantillas aprobadas; el texto debe limitarse a datos de cita y datos de contacto del consultorio.
- Ofrecer acciones de confirmar, cancelar o solicitar cambio, según el tipo de plantilla y componentes soportados/aprobados.
- Recibir estados y respuestas por webhook; validar firma/origen según el mecanismo documentado por Meta.
- Guardar ID de mensaje externo, plantilla, destinatario minimizado, estado, timestamps, intentos y errores.
- Permitir pausa global, pausa por paciente y retiro de comunicaciones.
- Tener fallback: alerta de fallo y opción de abrir WhatsApp manual con texto preparado.

### 12.2 Parámetros iniciales propuestos

| Parámetro | Valor inicial propuesto |
|---|---|
| Momento | 24 horas antes de la cita; configurable por el administrador. |
| Idioma | Español (Colombia), sujeto a aprobación de plantilla. |
| Categoría | Plantilla de utilidad para recordatorio/gestión de cita, según clasificación final de Meta. |
| Datos permitidos | Nombre, fecha/hora, nombre del consultorio, ubicación/contacto y enlace de gestión seguro. |
| Datos prohibidos | Diagnóstico, tratamiento, historia clínica, imágenes, resultados, información sensible o detalles que revelen una condición. |
| Ausencia de respuesta | La cita permanece pendiente; no se convierte automáticamente en confirmada. |
| Reintentos | Política limitada y configurable, sin duplicar mensajes; alertar después del máximo. |
| Ventana/plantillas | Cumplir las reglas vigentes de Meta para mensajes de plantilla, mensajes de servicio y ventanas de atención. |
| Costos | Revisar tarifas vigentes de Meta y del proveedor, si se usa intermediario; no fijar precio en código. |

### 12.3 Secuencia técnica

| Componente | Responsabilidad |
|---|---|
| Scheduler | Busca citas próximas y crea trabajo de envío una sola vez. |
| Outbox / cola | Conserva eventos pendientes para evitar perder mensajes por caída del servicio. |
| WhatsApp adapter | Envía la plantilla a Cloud API con credencial segura. |
| Webhook controller | Verifica el evento y lo registra; responde rápidamente y delega el procesamiento. |
| Event processor | Deduplica por ID de evento/mensaje, interpreta respuesta y cambia el estado permitido. |
| Appointment service | Aplica reglas de negocio, crea historial y notifica a la consola. |
| Monitoring | Alerta por errores de autenticación, plantillas pausadas, límite de envío y webhook no disponible. |

---

## 13. Arquitectura técnica de referencia

La arquitectura final se aprobará en diseño técnico, pero se recomienda una estructura simple, mantenible y preparada para incorporar integraciones sin acoplar la lógica clínica a proveedores externos.

| Capa | Propuesta de referencia | Responsabilidad |
|---|---|---|
| Frontend interno | React + TypeScript (SPA/PWA). | Consola responsive para agenda, pacientes, clínica y administración. |
| Portal paciente | React + TypeScript, rutas públicas protegidas por tokens. | Consulta puntual y firma desde móvil; sin credenciales permanentes obligatorias. |
| Backend | Java 21 + Spring Boot REST API. | Reglas de negocio, permisos, auditoría, PDF, firma, agenda, pagos y webhooks. |
| Base de datos | PostgreSQL. | Datos relacionales, transacciones, restricciones e historial. |
| Archivos | Object storage privado con cifrado y URLs firmadas de corta duración. | PDF, radiografías, imágenes y anexos; evitar bucket público. |
| Mensajería | WhatsApp Business Platform Cloud API. | Plantillas, mensajes, respuesta y estados vía webhook. |
| Infraestructura | Linux, reverse proxy, TLS, contenedores y gestor de secretos. | Despliegue, red, monitoreo, backups y operación. |
| Observabilidad | Logs estructurados, métricas y alertas. | Seguimiento de disponibilidad, tareas, errores y seguridad. |

### 13.1 Límites de confianza

- El navegador nunca se conecta directamente a PostgreSQL ni almacena secretos de Meta.
- Los documentos clínicos se descargan solo tras autorización del backend.
- Los enlaces de firma no son identificadores de paciente ni permiten recorrer documentos.
- El webhook de Meta no debe aceptar cambios de estado sin verificar autenticidad, idempotencia y contexto.
- Los archivos deben validar extensión, MIME, tamaño, antivirus/escaneo y nombre generado por el servidor.

> La arquitectura anterior es una referencia funcional/técnica, no una orden de reescribir un proyecto existente sin auditoría. Antes de cambiar tecnologías, el agente debe inspeccionar el repositorio real, su estado, dependencias y despliegue, y justificar cualquier decisión de migración.

---

## 14. Criterios de aceptación y pruebas

Una fase no se considera terminada solo porque compila. Debe cumplir los criterios funcionales, de seguridad y de regresión definidos para ella.

### 14.1 Criterios de aceptación

| ID | Área | Criterio de aceptación |
|---|---|---|
| CA-01 | Pacientes | Al buscar por documento se encuentra el paciente existente y se evita crear duplicado accidental. |
| CA-02 | Roles | Un usuario auxiliar no puede consultar endpoints ni archivos clínicos fuera de sus permisos, incluso invocando la API directamente. |
| CA-03 | Agenda | No se puede reservar una franja que ya esté ocupada por otra cita del odontólogo. |
| CA-04 | Reprogramación | Al reprogramar se conserva el historial y se cancela el recordatorio de la cita anterior. |
| CA-05 | WhatsApp | Una respuesta de confirmación válida actualiza la cita una sola vez; la repetición del webhook no duplica efectos. |
| CA-06 | WhatsApp | Si no hay consentimiento/canal habilitado, no se envía mensaje; si falla el proveedor, queda alerta y opción manual. |
| CA-07 | Historia clínica | Cada nota cerrada conserva autor, fecha/hora y no puede sobrescribirse silenciosamente. |
| CA-08 | Odontograma | El usuario puede seleccionar pieza/superficie en desktop y móvil y consultar cambios previos. |
| CA-09 | Documentos | Una nueva versión de plantilla no modifica un consentimiento previamente firmado. |
| CA-10 | Firma remota | Un enlace vencido, usado, alterado o con OTP incorrecto no permite firmar. |
| CA-11 | Firma remota | El servidor conserva PDF exacto, hash, identidad/representación, método, aceptación y timestamps. |
| CA-12 | Firma presencial | Es posible revisar el contenido completo y dibujar firma con dedo; la firma queda vinculada a paciente y documento. |
| CA-13 | Menores | El sistema obliga a registrar representante y relación antes de completar firma cuando sea necesario. |
| CA-14 | Acceso | El enlace de descarga expira y no puede ser compartido para abrir indefinidamente el documento. |
| CA-15 | Finanzas | Los abonos recalculan saldo de manera transaccional y no cambian el contenido clínico. |
| CA-16 | Auditoría | Acceso, edición, firma, descarga, cambio de rol y anulación quedan registrados. |
| CA-17 | Backup | Existe evidencia de una restauración exitosa en un entorno controlado. |
| CA-18 | Responsive | Flujos de registro, consulta, lectura y firma funcionan en Android/iOS y en 360 px, 390 px, tablet y desktop. |

### 14.2 Pruebas obligatorias

- Pruebas unitarias de reglas de cita, permisos, estados de documentos, hash y saldo.
- Pruebas de integración PostgreSQL para concurrencia, idempotencia y transacciones.
- Pruebas API con roles permitidos y no permitidos.
- Pruebas de firma: enlace expirado, OTP errado, repetición, doble envío, cambio de plantilla, cierre de navegador y reconexión.
- Pruebas WhatsApp sandbox/test: envío aceptado, rechazado, entregado, no entregado, respuesta repetida y webhook fuera de orden.
- Pruebas de backup y restauración; revisión de permisos de almacenamiento.
- Pruebas responsive y de accesibilidad de formularios clínicos y firma.
- Pruebas de seguridad sobre acceso directo a PDF, IDOR, CSRF/XSS, subida de archivos y exposición de secretos.

---

## 15. Plan de implementación por fases

### 15.1 Orden recomendado del MVP

El primer MVP utilizable debe completar F0, F1, F2 y una versión controlada de F3. WhatsApp automático se integra después de validar agenda y estados para no enviar recordatorios sobre citas incorrectas. El portal remoto y los enlaces de firma se habilitan únicamente cuando el flujo presencial, la evidencia y la seguridad estén probados.

| Fase | Objetivo y entregables | Condición para avanzar |
|---|---|---|
| F0 – Base segura | Repositorio, entornos, CI, autenticación, roles, consultorio, auditoría, PostgreSQL, almacenamiento privado y migraciones. | Autenticación/roles probados; acceso directo no autorizado bloqueado; backup inicial. |
| F1 – Pacientes y agenda | CRUD de pacientes, responsables, privacidad, servicios, agenda, estados, reprogramación y dashboard operativo. | Flujos FL-01/FL-02 con mensajes simulados y sin duplicados. |
| F2 – Historia clínica | Anamnesis, antecedentes, examen, odontograma, diagnóstico, plan, evolución, anexos y adendas. | FL-03/04/08 completos; pruebas de trazabilidad y permisos. |
| F3 – Tratamientos, documentos y firma | Planes, biblioteca, versiones, asociación documento-procedimiento, PDF, firma presencial/remota y evidencia. | FL-05/06/07; documentos firmados inmutables y prueba de identidad revisada. |
| F4 – WhatsApp automático | Onboarding Meta, plantillas, scheduler, outbox, Cloud API, webhook, confirmación/cambio y panel de errores. | CA-05/06 y pruebas reales controladas; opt-in y plantillas aprobadas. |
| F5 – Finanzas y reportes | Pagos, abonos, saldos, gastos básicos, reportes y exportación. | Conciliación de saldos y permisos verificados. |
| F6 – Preparación de producción | Revisión normativa, política de privacidad, contrato con proveedores, seguridad, restauración, UAT y capacitación. | Aprobación del odontólogo responsable y cierre de riesgos críticos. |

---

## 16. Riesgos, dependencias y decisiones pendientes

| Riesgo / dependencia | Impacto | Tratamiento |
|---|---|---|
| Formatos clínicos y consentimientos no revisados | Un formato genérico puede omitir riesgos, alternativas o información específica del procedimiento. | El odontólogo aprueba cada tipo y versión; revisión jurídica cuando aplique. |
| Interpretación normativa de IHCE/RDA | Podría requerirse un resumen, integración o proceso adicional según prestador/servicio. | Validar aplicabilidad antes de producción; no asumir exención. |
| Mecanismo de firma insuficiente | Disputa sobre identidad, voluntad o integridad del documento. | Diseñar autenticación, contexto, hash y trazabilidad; obtener concepto jurídico. |
| Acceso indebido a datos clínicos | Afectación grave de confidencialidad. | Mínimo privilegio, auditoría, cifrado, pruebas de autorización y gestión de incidentes. |
| WhatsApp: aprobación de número/plantillas | Retrasa automatización o cambia experiencia de respuesta. | Iniciar onboarding y aprobación de plantillas antes de F4; disponer de fallback. |
| Costo de mensajes/almacenamiento | Costo operativo variable. | Medir uso; revisar tarifa oficial y cotización de proveedores antes de decidir plan. |
| Pérdida o corrupción de documentos | Riesgo clínico y legal. | Object storage privado, checksums, backups y restauración probada. |
| Uso de datos reales en pruebas | Exposición innecesaria. | Datos sintéticos; anonimización; ambiente de pruebas separado. |

### 16.1 Decisiones que deben cerrarse antes del diseño técnico

- Validar con el odontólogo los campos definitivos de anamnesis, examen, odontograma, diagnósticos y evolución.
- Confirmar nomenclatura de odontograma; se propone FDI, pero requiere aceptación del profesional.
- Entregar y aprobar los formatos reales de consentimiento y autorizaciones por procedimiento.
- Definir cuáles procedimientos requieren documentos y quién puede cambiar esa matriz.
- Definir proceso de verificación presencial y remota, incluyendo menores y representantes.
- Definir quién será responsable del tratamiento de datos y qué proveedores actuarán como encargados.
- Confirmar el número y cuenta de WhatsApp Business que se utilizarán, acceso a Meta Business Manager y responsable de aprobación de plantillas.
- Confirmar horarios de consulta, zona horaria, duración por servicio y política de tardanza/cancelación/no-show.
- Validar obligaciones de habilitación, custodia, interoperabilidad y reporte del consultorio concreto.
- Confirmar con Salud & Estética Dental los datos comerciales definitivos: logo aislado, nombre oficial, dirección, número de WhatsApp, horarios, datos del profesional y precios/duración de servicios.

---

## 17. Anexo A. Catálogo inicial de documentos

| Documento | Cuándo aplica | Datos / control esencial |
|---|---|---|
| Consentimiento informado por procedimiento | Según tratamiento/procedimiento. | Descripción comprensible, objetivo, beneficios esperados, riesgos, alternativas, consecuencias de no realizarlo, preguntas y decisión. |
| Consentimiento general de atención | Cuando lo defina el protocolo y marco aplicable. | No reemplaza consentimientos específicos cuando sean necesarios. |
| Autorización de anestesia | Cuando corresponda al procedimiento y protocolo. | Tipo/alcance, información explicada y aceptación. |
| Autorización de fotografías clínicas | Cuando se tomen fotografías y según finalidad. | Separar uso asistencial del uso docente/promocional; no presumir permiso para marketing. |
| Autorización de tratamiento de datos | Al recopilar datos personales según base legal y política. | Finalidades, responsable, derechos, canales y evidencia. |
| Consentimiento/representación de menor | Cuando el paciente sea menor o aplique representación. | Datos del representante, parentesco, evidencia de representación y asentimiento cuando proceda. |
| Recomendaciones e indicaciones postoperatorias | Después de procedimientos que las requieran. | Fecha, procedimiento, indicaciones individualizadas y constancia de entrega. |
| Autorización para envío de comunicaciones | Cuando se requiera permiso específico para canal/finalidad. | Canal, finalidad, alcance, fecha, fuente y mecanismo de retiro. |

Cada formato debe tener propietario, código, versión, fecha de aprobación, vigencia, procedimiento asociado, campos variables, texto aprobado y regla de retiro. El odontólogo debe poder suspender un formato y seleccionar la versión vigente sin alterar registros anteriores.

---

## 18. Anexo B. Fuentes normativas y técnicas consultadas en el documento base

Las siguientes referencias provienen del documento funcional base. Orientan el diseño; deben verificarse el texto consolidado, vigencia, modificaciones y aplicabilidad antes de producción.

1. **Ministerio de Salud – Normatividad de Historia Clínica Electrónica e Interoperabilidad.** Listado institucional que incluye, entre otras, Resoluciones 866 de 2021, 1888 de 2025 y 1799 de 2026.  
   https://minsalud.gov.co/ihce/Paginas/Normatividad.aspx
2. **Resolución 1995 de 1999 – Manejo de la Historia Clínica.** Reglas generales de manejo, reserva, organización y contenido de la historia clínica.  
   https://normograma.invima.gov.co/normograma/compilacion/docs/resolucion_minsalud_r1995_99.htm
3. **Resolución 839 de 2017 – Retención y conservación de historias clínicas.** Incluye plazo mínimo de retención de 15 años desde la última atención con distribución de archivo de gestión/central, conforme a la referencia del documento base.  
   https://www.minsalud.gov.co/Normatividad_Nuevo/Resolucion%20No%20839%20de%202017.pdf
4. **Resolución 3100 de 2019 – Inscripción y habilitación de servicios de salud.** Referencia para revisar requisitos de habilitación y condiciones del prestador.  
   https://www.cancilleria.gov.co/normograma/compilacion/docs/resolucion_minsaludps_3100_2019.htm
5. **Ley 1581 de 2012 – Protección de datos personales.** Incluye datos sensibles y deberes de información/autorización aplicables al tratamiento.  
   https://www.funcionpublica.gov.co/eva/gestornormativo/norma.php?i=49981
6. **Decreto 2364 de 2012 – Firma electrónica.** Criterios de confiabilidad, apropiabilidad, identidad e integridad para firma electrónica.  
   https://www.funcionpublica.gov.co/eva/gestornormativo/norma.php?i=50583
7. **Meta for Developers – WhatsApp Business Platform.** Documentación oficial de Cloud API, plantillas, mensajería, precios, autenticación y webhooks.  
   https://developers.facebook.com/documentation/business-messaging/whatsapp/overview/

---

## 19. Cierre y autorización funcional

Con esta versión queda definido el alcance funcional inicial de Sonrisa para comenzar el diseño técnico y la descomposición en historias de usuario. Las decisiones señaladas como pendientes deben resolverse antes de activar atención con pacientes reales o habilitar firma remota productiva.

**Validación previa a producción:** odontólogo responsable, responsable del consultorio y responsable técnico deberán dejar constancia de la revisión y aprobación de los pendientes clínicos, jurídicos y operativos.
