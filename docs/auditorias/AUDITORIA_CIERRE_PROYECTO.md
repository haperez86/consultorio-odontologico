# Auditoría general de cierre del proyecto

Fecha: 2026-12-24. Rama `feat/documents-professional-link`, HEAD `bfea902`, con cambios locales sin commit.
Alcance: auditoría, diagnóstico y planificación. No se modificó código, configuración ni base de datos.

## 1. Conclusión

**El sistema no está listo para usarse con pacientes reales.** La mayor parte del producto está construida y sus pruebas automáticas pasan. Falta demostrar que funciona completo, con el servidor y la base reales, con los tres roles y con respaldo recuperable.

- **Ningún módulo de los 18 cumple hoy la condición de terminado y verificado.** Desde R2, la validación en pantalla se hizo con respuestas simuladas.
- **Hay siete pendientes P0** (sección 10). Cuatro son de operación y seguridad, dos de validación y uno de protección del código.
- **Tres dependencias son externas:** el odontólogo, la infraestructura y Meta.
- **Los requisitos RF-051 a RF-135 siguen en borrador (v1.1).** Finanzas y buena parte de Documentos los implementan sin que el odontólogo los haya aprobado.

### Cómo leer la evidencia

| Marca | Significado |
|---|---|
| **Hoy** | Ejecutado o leído en el código durante esta auditoría |
| **Documentado** | Resultado de una ejecución anterior, tomado del documento citado; no se repitió |
| **No verificado** | No hay evidencia suficiente |

Los niveles P0 a P3 de este documento miden el riesgo para el cierre. No son la columna de prioridad de la especificación v1.0; cuando difieren, se indica.

## 2. Inventario inicial de Git

| Dato | Valor |
|---|---|
| Archivos modificados | 173 (+6843 / −2633 líneas) |
| Archivos sin seguimiento | 2330 |
| Total de entradas por archivo | 2503 |
| Eliminados / preparados para commit | 0 / 0 |
| Commits por delante de `origin/main` | 87 |

La rama nunca se subió: en el remoto solo están `main` y `feat/fase-0-base-tecnica`. El trabajo desde F1 no está en ningún commit.

## 3. Estado de las fases

| Fase | Estado real | Evidencia | Falta |
|---|---|---|---|
| R0 Base visual | TERMINADO Y VERIFICADO | Tokens y estilos en el código; pruebas de hoy | Nada propio de la fase |
| R1 Estructura y navegación | TERMINADO Y VERIFICADO | Navegación por permisos en el código; 145 capturas documentadas | Nada propio de la fase |
| R2 Panel | IMPLEMENTADO, PENDIENTE DE VALIDACIÓN | Código, 33 pruebas del Panel y Chrome con servidor simulado | Vencimiento de sesión con servidor real |
| R3 Agenda | IMPLEMENTADO, PENDIENTE DE VALIDACIÓN | Código y 90 capturas documentadas | Backend real; actualización automática no implementada |
| R4 Pacientes (R4.1 a R4.3) | IMPLEMENTADO, PENDIENTE DE VALIDACIÓN | Código y pruebas | Backend real y cuentas de cada rol |
| R5.1 PDF y cambios sin guardar | IMPLEMENTADO, PENDIENTE DE VALIDACIÓN | Código y pruebas | Teléfonos reales; comprobantes de Gastos quedaron fuera |
| R5.2 Documentos | IMPLEMENTADO, PENDIENTE DE VALIDACIÓN | Código y pruebas | Backend real |
| R5.3 Historia clínica | IMPLEMENTADO, PENDIENTE DE VALIDACIÓN | Código y pruebas de identidad | Backend real; la banda de alertas no tiene aprobación clínica |
| R5.4-A Integridad | IMPLEMENTADO, PENDIENTE DE VALIDACIÓN | Corrige I-01 a I-04 y I-08 a I-10 | Backend real; I-05 sigue abierto |
| R5.4-A2 Cambios y errores | IMPLEMENTADO, PENDIENTE DE VALIDACIÓN | Corrige I-06 e I-07 | Backend real |
| R5.4-B Odontograma | BLOQUEADO POR VALIDACIÓN CLÍNICA | Solo propuesta, maquetas y cuestionario | Respuestas del odontólogo y aprobación del usuario |
| R5.4-C Atenciones y evoluciones | NO IMPLEMENTADO | Solo diagnóstico | Autorización e implementación |
| R5.4-D Planes y línea de tiempo | NO IMPLEMENTADO | Solo diagnóstico | No figura en la solicitud de cierre; decidir si entra |

R0 y R1 se consideran cerradas porque son visuales y no dependen de datos. Sus límites generales (teléfono físico y lector de pantalla) se tratan en M-23.

## 4. Frontend: los 18 módulos

«Listo» indica si puede empezar la validación con backend real. No significa que esté aprobado.

| Módulo | Implementado | Incompleto o con problemas | Validación pendiente | ¿Listo? |
|---|---|---|---|---|
| 1. Autenticación | Inicio, cierre y cambio de contraseña | Sin recuperación de acceso (RF-001) | Usuario | Sí |
| 2. Panel | Indicadores, próxima cita y respuestas | «Menores sin representante» da solo un total | Usuario | Sí |
| 3. Agenda y citas | Cuatro vistas, filtros, alta, edición, estados y reprogramación | Sin horario ni bloqueos. Una cita PROGRAMADA no se reprograma sin pasar antes a pendiente. `/agenda/nueva` puede mostrar un paciente distinto al de la dirección tras cambiarla | Usuario | Sí |
| 4. Pacientes | Lista, alta, edición, ficha, representantes, consentimiento y preferencias | «Nueva cita» se ofrece para inactivos; el servidor la rechaza | Usuario | Sí |
| 5. Historia clínica | Resumen, anamnesis, alergias, medicamentos, línea de tiempo y adendas | Línea de tiempo con títulos genéricos y sin documentos | Odontólogo: campos y banda de alertas | Sí |
| 6. Odontograma | Adulta y temporal, superficies, historial | Condiciones sin validar. «Sin hallazgos» también en piezas nunca registradas (B-08). Un solo registro de pieza completa a la vez (B-07) | Odontólogo: cuestionario de R5.4-B | Parcial |
| 7. Hallazgos y diagnósticos | Registro, revisión e historial | Los hallazgos no se editan; solo se agregan | Odontólogo | Sí |
| 8. Planes | Planes, ítems, sesiones y estados | **I-05:** se pide motivo de cancelación y el servidor lo descarta | Odontólogo | Sí |
| 9. Atenciones y procedimientos | Apertura, examen, procedimientos, cierre y adenda | R5.4-C pendiente. La pieza del procedimiento es texto libre (I-11) | Odontólogo | Sí |
| 10. Documentos clínicos | Plantillas, versiones, reglas, emisión, revisión y anulación | Formatos reales sin aprobar; 11 no caben en su área de firma según el catálogo | Odontólogo | Parcial |
| 11. Consentimientos informados | Usa el motor de Documentos | No hay formato clínico aprobado para uso real. Falta el asentimiento del menor (RF-040) | Odontólogo | Parcial |
| 12. Firmas | Presencial, representante y testigo | **La firma remota está deshabilitada:** no existe canal seguro | Usuario y odontólogo | Solo presencial |
| 13. PDF | Visor propio, descarga, hash y verificación | Lectura de más de 5 minutos bloquea la sesión. El visor nativo no registra sus descargas | Odontólogo: fidelidad con Word (P-13) | Sí |
| 14. Finanzas y órdenes | Tarifas, órdenes, pagos, gastos, laboratorios y reportes | Sin cierre de caja ni períodos. Reglas en borrador. El comprobante de gasto se abre fuera del bloqueo de sesión | Usuario y odontólogo | Sí |
| 15. Configuración del consultorio | Alta y edición de profesionales | **No hay pantalla para los datos del consultorio**, aunque existe la API. Sin horario (RF-004) | Usuario | No |
| 16. Usuarios y permisos | Usuarios, roles y restricciones de F2 | La auditoría no tiene pantalla. No se puede crear ni recuperar una cuenta DENTIST | Usuario | Sí |
| 17. Notificaciones | Pantalla de WhatsApp y simulación | Nunca probado con Meta real | Usuario | Solo simulado |
| 18. Sesiones e inactividad | Bloqueo a los 5 minutos, sincronización entre pestañas y limpieza | Al bloquear se pierde lo no guardado, por decisión de seguridad | Usuario | Sí |

**Pruebas declaradas por módulo** (conteo estático de hoy en los archivos `*.spec.ts`; una prueba parametrizada cuenta una vez, por eso suma menos que los 1094 casos ejecutados): clínica 221, documentos 205, finanzas 111, pacientes 90, agenda 72, núcleo y sesión 66, Panel 33, firma pública 23, servicios 19, componentes comunes 18, WhatsApp 17, administración 12, profesionales 12, estructura 9 e inicio de sesión 8.

## 5. Backend

Se revisaron de forma estática 223 operaciones HTTP, la configuración de seguridad, los trabajos programados y las 30 migraciones.

| Hallazgo | Clasificación | Evidencia |
|---|---|---|
| Autorización por operación. Toda operación tiene permiso propio, salvo las públicas previstas, la sesión y los reportes, que lo comprueban en `ReportService` | Funciona y está comprobado | Lectura de hoy y pruebas web sin base de hoy |
| Cruce de citas impedido por la base | Funciona y está comprobado | Restricción `appointment_no_overlap` en V11; suite documentada con PostgreSQL |
| Atenciones cerradas inmutables y adendas | Funciona y está comprobado | Disparadores de V12; suite documentada |
| Pagos, saldos e idempotencia | Funciona y está comprobado | Suite documentada con PostgreSQL; sus reglas siguen en borrador |
| Protección de documentos por id (F1) y de roles (F2) | Implementado, pero sin validar contra el backend real | Pruebas sin base de hoy. No se han probado con PostgreSQL |
| Repetición de respuestas de WhatsApp | Implementado, pero sin validar contra el backend real | 24 pruebas documentadas; nunca con Meta |
| Gestión documental y PDF | Implementado, pero sin validar contra el backend real | Ciclo documentado en `CIERRE_MODULO_DOCUMENTOS.md`, anterior a F1 |
| Datos del consultorio y consulta de auditoría | Parcialmente implementado | API sin pantalla |
| Reportes (RF-044) | Parcialmente implementado | Solo financieros |
| Motivo de cancelación del plan (I-05) | Parcialmente implementado | `TreatmentPlanController`: el motivo no llega al servicio |
| Anexos clínicos (RF-030), exportación del expediente (RF-047), retención (RF-046), recuperación de acceso (RF-001) y asentimiento (RF-040) | No implementado | No hay operación, tabla ni campo |
| Acceso de ASSISTANT a documentos y permisos del odontólogo para crear pacientes y citas | Requiere decisión funcional | Hoy DENTIST consulta pacientes y agenda, y atiende citas, pero no las crea |
| Catálogo de condiciones, ortodoncia (Q1 a Q15), alertas y formatos | Requiere decisión clínica | `validated=false`; preguntas abiertas en la v1.1 |
| Canal de entrega, HTTPS, copias externas, monitoreo y Meta | Requiere infraestructura externa | Secciones 8 y 10 |

**Diferencias entre frontend y backend.** Tienen API y no se usan en pantalla: la actualización de los datos del consultorio, la consulta de auditoría y la revocación de enlaces de firma. La última es intencional mientras no exista canal. El motivo de cancelación se pide en pantalla y no tiene destino en el servidor.

**Errores.** Las respuestas usan un formato común, sin trazas ni SQL. No hay API documentada de forma automática (RNF-13).

## 6. Seguridad

No puede afirmarse que la seguridad esté lista para producción: no hay evidencia obtenida con el backend real y cuentas de los tres roles.

| Tema | Estado | Detalle |
|---|---|---|
| Denegación por defecto | Implementado | `anyRequest().denyAll()` |
| Separación de roles | Implementado, sin validar en real | ADMIN no tiene permisos clínicos ni de documentos. ASSISTANT tampoco. ADMIN y DENTIST no coinciden en una cuenta |
| Paciente y recurso | Implementado, sin validar en real | Las consultas filtran por historia y devuelven 404 |
| Sesión | Implementado, sin validar en real | Cookie `HttpOnly`, `Secure`, `SameSite=Lax`; 30 minutos en servidor y bloqueo a los 5 en pantalla |
| 401 y 403 | Comprobado hoy en parte | Una petición anónima a pacientes devolvió 401, sin datos y con `no-store` |
| CSRF | Implementado | Excepciones: firma pública y webhook, con credencial propia |
| Límite de intentos | Parcial | Hay límite de inicio de sesión, bloqueo de cuenta y límite de OTP. El cambio de contraseña no tiene tope (E5) |
| Dirección del cliente | Pendiente de infraestructura | Se usa la dirección directa. Detrás de un proxy, todos los usuarios compartirían límite y la auditoría guardaría la del proxy (E4) |
| Archivos y PDF | Implementado, sin validar en real | Sin enlaces públicos; verificación SHA-256; descarga como adjunto. No se analiza contenido activo del PDF (E1) |
| Exposición en la dirección | Aceptable | Solo identificadores internos; sin nombres, documentos ni teléfonos |
| Cambio de paciente con peticiones en curso | Implementado, sin validar en real | R5.3 y R5.4-A |
| Escrituras repetidas o simultáneas | Implementado | Versiones en clínica, bloqueos en finanzas y clave de idempotencia |
| Auditoría | Parcial | Más de 100 tipos de evento, solo inserción. **La cuenta de la aplicación es dueña de la tabla y puede desactivar esa protección** |
| Cabeceras | Parcial | `nosniff` y `X-Frame-Options`. No hay política de contenido (CSP) |
| Contraseña temporal | Parcial | Obliga a cambiarla, pero no caduca (E6) |
| Cifrado en reposo | No implementado | Archivos y respaldos sin cifrar |

**Limitaciones inherentes.** El sistema no puede retirar un archivo ya descargado, impreso o fotografiado. El bloqueo tampoco alcanza lo abierto fuera de la aplicación.

**Servicio en ejecución.** El proceso del puerto 8080 inició el 23/12. Las clases compiladas ese día, a las 07:13, son posteriores a los últimos cambios de F1 y F2. Es probable que ya los ejecute y que V30 esté aplicada en `sonrisa_dev`, pero no se comprobó. Los documentos anteriores decían que no estaban aplicados.

## 7. Base de datos (revisión estática)

- **Migraciones:** 30, de V1 a V30, consecutivas. No se consultó cuáles están aplicadas.
- **Integridad:** claves foráneas con borrado restringido, comprobaciones de estado y fechas, y claves compuestas que impiden vincular datos de historias distintas en planes y pagos.
- **Historial:** auditoría, eventos, cierres clínicos y movimientos financieros protegidos con disparadores.
- **Índices:** de 181 claves foráneas declaradas en línea, 111 no tienen índice que empiece por esa columna; 67 apuntan a usuarios. Es un conteo aproximado por texto. Con el volumen de un consultorio no es un bloqueo; conviene medir.
- **Reglas solo en la aplicación:** el máximo de un DENTIST activo no lo garantiza la base.
- **Historias sin número:** V17 deja en blanco las existentes y exige asignarlo manualmente.
- **Pendiente de validar:** la migración completa sobre una base vacía, la actualización desde una copia de la base actual y los permisos con roles separados.

## 8. Infraestructura e integraciones

| Área | Estado | Pendiente |
|---|---|---|
| Sede y profesional | API disponible | Pantalla de datos, horario y datos definitivos del consultorio |
| Almacenamiento privado | Fuera de carpetas públicas, con hash y permisos | Ubicación definitiva, cifrado, análisis de archivos, retención. La reconciliación automática está apagada |
| Respaldos | Guion manual para base y archivos | Sin automatización, copia externa ni cifrado. El último en `backups/` es del 12/12 |
| Recuperación | Guion existente | **Ninguna restauración verificada.** CA-17 no se cumple |
| WhatsApp | Envío, plantillas, webhook firmado, reintentos y confirmación en código | Cuenta, plantillas aprobadas, webhook HTTPS y prueba controlada. Todo sigue apagado por defecto |
| Respuesta del paciente | Confirma o rechaza; la cita no cambia sola | La solicitud de cambio (RF-016) no existe. Decidir si la respuesta debe cambiar el estado |
| CI | Compila y prueba ambos lados en GitHub | Nunca se ejecutó en esta rama. No analiza dependencias vulnerables |
| Despliegue | No existe | Entorno, HTTPS, proxy, secretos y procedimiento de reversión |
| Logs y monitoreo | Solo estado de salud | Registros estructurados, métricas y alertas (RNF-14) |

No se enviaron mensajes, no se procesó la cola y no hubo acciones en Meta.

## 9. Pruebas

### Ejecutadas hoy

| Ejecución | Resultado |
|---|---|
| Frontend, suite completa (`ng test --watch=false`) | **1094 de 1094**, 87 archivos |
| Compilación de producción, en carpeta temporal | Correcta. Aviso previo: `agenda.page.scss` supera el presupuesto por 46 bytes |
| Backend sin base de datos, 45 clases en una copia aislada, sin `.env` y con la conexión dirigida a un puerto cerrado | **289 pruebas: 274 correctas, 0 fallos, 0 errores, 15 omitidas** |

### No ejecutadas

Las 100 clases que necesitan PostgreSQL (716 métodos por conteo estático), porque crean esquemas `it_*`. La última ejecución completa documentada, anterior a F1 y F2, dio 940 pruebas, 0 fallos, 2 errores por falta de permiso para crear roles y 20 omitidas (`WHATSAPP_FASE3_CONFIRMACION_CITAS.md`, sección 7).

### Cobertura por tipo

| Tipo | Estado |
|---|---|
| Unitarias, componentes y servicios del frontend | Vigentes, ejecutadas hoy |
| Navegación, identidad del paciente y sesión | Vigentes, ejecutadas hoy con respuestas simuladas |
| Seguridad y permisos sin base | Vigentes, ejecutadas hoy |
| Integración del backend y concurrencia | Documentadas; **no repetidas tras F1 y F2** |
| Responsive | Documentada en Chrome, de 320 a 1440 px. Sin teléfonos físicos, Safari ni Firefox |
| Accesibilidad | Contraste, tamaños y foco. Sin lector de pantalla |
| Recorrido completo con backend real | **No existe** para los rediseños R2 a R5.4 ni para las reglas F1 y F2 |
| Manuales con los tres roles | **No realizadas** |
| Carga y rendimiento (RNF-06) | No realizadas |

## 10. Matriz maestra de cierre

| ID | Módulo o requisito | Estado real | Evidencia | Pendiente | Prioridad | Dependencia |
|---|---|---|---|---|---|---|
| M-01 | Protección del código | PARCIALMENTE IMPLEMENTADO | 2503 entradas locales; 87 commits sin subir | Commits ordenados y copia en remoto privado | P0 | Autorización del usuario |
| M-02 | Respaldo y restauración (RF-048, CA-17) | PARCIALMENTE IMPLEMENTADO | Guiones; copia del 12/12 | Respaldo automático y restauración probada | P0 | Base separada |
| M-03 | Roles F1 y F2 con backend real (CA-02) | IMPLEMENTADO, PENDIENTE DE VALIDACIÓN | Pruebas sin base de hoy | PostgreSQL aislado y tres cuentas | P0 | M-06 |
| M-04 | Cuenta y recuperación del odontólogo (RF-001) | REQUIERE DECISIÓN | Bloqueo de F2 | Elegir canal seguro e implementarlo | P0 | Proveedor de correo |
| M-05 | Entorno seguro: HTTPS, cifrado y roles de base (RNF-01, RNF-03) | BLOQUEADO POR INFRAESTRUCTURA | Guiones de roles sin aplicar | Entorno, cifrado y separación de cuentas | P0 | Contratación y administrador de base |
| M-06 | Flujos clínicos de extremo a extremo | IMPLEMENTADO, PENDIENTE DE VALIDACIÓN | Pruebas simuladas | Recorrido con datos sintéticos y servidor real | P0 | Entorno de pruebas |
| M-07 | Odontograma y condiciones (RF-024, RF-025, R5.4-B) | BLOQUEADO POR VALIDACIÓN CLÍNICA | Cuestionario entregado | Respuestas, implementación y B-07, B-08 | P0 | Odontólogo |
| M-08 | Formatos y consentimientos reales (RF-031 a RF-035) | BLOQUEADO POR VALIDACIÓN CLÍNICA | Catálogo documental | Aprobar textos, ajustar 11 formatos y definir obligatorios | P1 | Odontólogo |
| M-09 | Atenciones y evoluciones (R5.4-C) | NO IMPLEMENTADO | Diagnóstico R5.4 | Implementar U-01, U-05, U-07, U-08, V-01, V-03, V-04 e I-11 | P1 | Autorización |
| M-10 | Motivo de cancelación (I-05) | REQUIERE DECISIÓN | Código | Guardarlo o dejar de pedirlo | P1 | Usuario |
| M-11 | Anamnesis, alertas y ortodoncia | BLOQUEADO POR VALIDACIÓN CLÍNICA | R5.3 y V20 | Aprobar campos, banda y Q1 a Q15 | P1 | Odontólogo |
| M-12 | Menores (RF-040) | PARCIALMENTE IMPLEMENTADO | Firma del representante | Asentimiento | P1 | Odontólogo |
| M-13 | Firma remota (RF-036, RF-037) | REQUIERE DECISIÓN | Deshabilitada en F1 | Incluirla en v1 o aplazarla formalmente | P1 | Canal seguro |
| M-14 | Agenda: horario, bloqueos y cita PROGRAMADA (RF-004, RF-012, RF-014) | PARCIALMENTE IMPLEMENTADO | Código | Horario, bloqueos, reprogramación y `/agenda/nueva` | P1 | Horario del consultorio |
| M-15 | Datos del consultorio (RF-004) | PARCIALMENTE IMPLEMENTADO | API sin pantalla | Pantalla y datos definitivos | P1 | Consultorio |
| M-16 | Consulta de auditoría (RF-045) | PARCIALMENTE IMPLEMENTADO | API sin pantalla | Pantalla de consulta | P1 | Ninguna |
| M-17 | Retención (RF-046) | REQUIERE DECISIÓN | Sin borrado de historias; sin política | Política validada por un profesional | P1 | Asesoría legal |
| M-18 | Almacenamiento endurecido (E1, E2) | PARCIALMENTE IMPLEMENTADO | Hash y permisos | Análisis de archivos y límite de descargas | P1 | M-05 |
| M-19 | Acceso endurecido (E4 a E7, CSP) | PARCIALMENTE IMPLEMENTADO | Sección 6 | Proxy, topes, caducidad y cabeceras | P1 | M-05 en parte |
| M-20 | Pruebas con PostgreSQL y CI | PARCIALMENTE IMPLEMENTADO | CI sin ejecutar en la rama | Suite completa en instancia aislada y CI en verde | P1 | M-01 |
| M-21 | WhatsApp (RF-015 a RF-017) | REQUIERE DECISIÓN | Código apagado | Decidir alcance; después Meta y prueba controlada | P1 si entra en v1; si no, P2 | Meta |
| M-22 | Monitoreo y despliegue (RNF-14) | BLOQUEADO POR INFRAESTRUCTURA | Solo salud | Entorno, registros, alertas y reversión | P1 | Contratación |
| M-23 | Dispositivos y accesibilidad (CA-18, RF-050) | IMPLEMENTADO, PENDIENTE DE VALIDACIÓN | Chrome emulado | Android, iOS, lector de pantalla | P1 | Equipos |
| M-24 | Finanzas (RF-042, RF-043 y borrador v1.1) | IMPLEMENTADO, PENDIENTE DE VALIDACIÓN | Suite documentada | Aprobar P-20 a P-35 y permisos | P1 | Usuario y odontólogo |
| M-25 | Permisos de ASSISTANT y DENTIST | REQUIERE DECISIÓN | Migraciones V8 y V12 a V14 | Confirmar documentos, pacientes y citas | P1 | Usuario |
| M-26 | Pacientes (RF-006 a RF-010) | IMPLEMENTADO, PENDIENTE DE VALIDACIÓN | R4 y pruebas de hoy | Recorrido real | P1 | M-06 |
| M-27 | Panel, sesión e inactividad | IMPLEMENTADO, PENDIENTE DE VALIDACIÓN | Pruebas de hoy | Vencimiento real | P1 | M-06 |
| M-28 | Servicios (RF-005) | IMPLEMENTADO, PENDIENTE DE VALIDACIÓN | Pruebas de hoy | Recorrido real y tarifas definitivas | P1 | Consultorio |
| M-29 | Comprobantes de Gastos | PARCIALMENTE IMPLEMENTADO | Se abren en otra pestaña | Usar el visor protegido | P1 | Autorización |
| M-30 | Exportación del expediente (RF-047) y copia al paciente (RF-039) | PARCIALMENTE IMPLEMENTADO | Descarga de documentos individuales | Exportación completa y canal seguro | P2 | M-13 |
| M-31 | Anexos clínicos (RF-030) | NO IMPLEMENTADO | Sin API | Carga, tipos y permisos | P2 | Odontólogo |
| M-32 | Planes y línea de tiempo (R5.4-D) | NO IMPLEMENTADO | Diagnóstico R5.4 | Confirmar alcance | P2 | Autorización |
| M-33 | Caja, períodos y utilidad | REQUIERE DECISIÓN | Borrador v1.1 | P-32 y P-34 | P2 | Usuario |
| M-34 | Reportes de agenda y tratamientos (RF-044) | PARCIALMENTE IMPLEMENTADO | Solo financieros | Definir cuáles hacen falta | P2 | Usuario |
| M-35 | Actualización automática de Agenda | NO IMPLEMENTADO | R3 | Diseño compatible con la sesión | P2 | Autorización |
| M-36 | API documentada, índices y rendimiento | NO IMPLEMENTADO | Secciones 5 y 7 | Medir y documentar | P3 | Ninguna |
| M-37 | Presupuesto de `agenda.page.scss` y componente de cita sin uso | PARCIALMENTE IMPLEMENTADO | Compilación de hoy | Limpieza autorizada | P3 | Ninguna |

## 11. Pendientes por prioridad

- **P0, impiden un uso seguro:** M-01 a M-07. M-01 no afecta directamente al paciente, pero un fallo del equipo perdería el proyecto.
- **P1, necesarios antes de producción:** M-08 a M-29. M-08 pasa a bloquear cualquier procedimiento que exija consentimiento. M-21 depende de la decisión de alcance.
- **P2, completan el producto:** M-30 a M-35.
- **P3, mejoras:** M-36 y M-37.

La v1.0 clasifica como P0 la firma remota, los recordatorios y la retención. Aplazarlos a otra versión exige una decisión expresa y dejarla registrada en la especificación.

## 12. Definición de proyecto terminado

El mensaje de solicitud llegó cortado en este punto, en «Los respaldos». Los criterios desde el 10 son una propuesta.

1. Todos los módulos comprometidos para v1 funcionan con el servidor real.
2. No quedan P0 abiertos. Los P1 están cerrados o aceptados por escrito.
3. Los permisos de ADMIN, DENTIST y ASSISTANT están verificados con cuentas reales de prueba, también por API directa.
4. Ninguna operación clínica puede quedar en el paciente equivocado, incluso con red lenta o cambio de paciente.
5. Los registros clínicos se guardan, se cierran y se corrigen con adenda sin pérdidas.
6. Los documentos solo los abre quien tiene permiso.
7. Las operaciones sensibles informan el fallo y no confirman lo que no ocurrió.
8. Bloqueo, vencimiento y cierre de sesión están validados con el servidor real.
9. Las 30 migraciones y las reglas de integridad pasan en una base limpia y en una copia.
10. Los respaldos son automáticos, cifrados y externos, y una restauración completa fue verificada.
11. El odontólogo aprobó odontograma, campos clínicos, alertas y formatos.
12. HTTPS, cuentas de base separadas, registros y alertas están activos.
13. La suite completa y el CI están en verde sobre la versión que se publica.
14. Los flujos principales funcionan en un Android y un iPhone reales.
15. El piloto controlado terminó sin incidentes P0 o P1 abiertos y existe aprobación final firmada.

El cumplimiento legal y sanitario requiere validación profesional; esta auditoría no lo declara.

## 13. Plan definitivo

El plan por bloques se entregó por separado para revisión. Tras aprobarse, puede incorporarse a esta carpeta.

## 14. Límites de esta auditoría

- Revisión del código y las migraciones por lectura dirigida, no línea por línea.
- No se abrió `.env`, `.env.local`, ningún respaldo ni archivos con posible información real.
- No se inició sesión ni se consultó `sonrisa_dev`. Contra el servidor en ejecución solo se hicieron tres peticiones anónimas: salud, marca pública y una a pacientes, que fue rechazada.
- No se ejecutaron pruebas con PostgreSQL ni validación en dispositivos.
