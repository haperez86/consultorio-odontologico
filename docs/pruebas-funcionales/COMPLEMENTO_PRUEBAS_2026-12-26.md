# Complemento de pruebas funcionales (2026-12-26)

Entorno desechable (PostgreSQL 17 nuevo, backend en 8081, frontend en 4201), datos `QA-FUNC-SONRISA-`, código del árbol de trabajo sin commit (incluye V31 y V32). No se corrigió código.

**Alcance:** la mayoría de los flujos se probó por API contra el backend real. Por pantalla se abrieron 21 vistas con los tres roles a 1280 px (sin errores de API ni desbordes; capturas en `evidencias/recorrido/`) y se probó el bloqueo por inactividad de ASSISTANT. No se repitió el recorrido en móvil ni se operaron los formularios nuevos por pantalla. Plantillas y firmas usaron documentos sintéticos, no los formatos del consultorio.

## Estado por módulo

«Completado» significa que lo pendiente se probó y respondió como se esperaba; no equivale a aceptación del consultorio.

| Módulo | Estado | Probado ahora | Hace falta |
|---|---|---|---|
| M01 Autenticación | Hace falta | Cambio de contraseña, bloqueo por intentos, vencimiento en servidor (configurado a 1 min) | Recuperación de acceso (RF-001): no existe |
| M02 Panel | Hace falta | Carga por pantalla | Avisos de respuestas de pacientes y de menores sin representante |
| M03 Agenda | Hace falta | Recepción crea, confirma, recibe; odontólogo atiende y completa | D-M03-02 y D-M03-03 |
| M04 Pacientes | Completado | Documento duplicado, inactivar, filtrar, reactivar | D-M04-01 (menor) |
| M05 Historia clínica | Completado | Versiones de anamnesis, finalizar alergia y medicamento, confirmar ortodoncia | Aprobación clínica de la banda de alertas |
| M06 Odontograma | Hace falta | Pieza ausente, temporal con datos, historial | D-M06-01; D-M06-03; cambio de paciente con el panel abierto; validar símbolos |
| M07 Diagnósticos | Completado | Resolver, historial, pieza inválida | Errores de guardado por pantalla |
| M08 Planes | Completado | Sesiones, ítem realizado desde la atención, cancelar plan e ítem con motivo | Aplicar V31 en el entorno local |
| M09 Atenciones | Completado | Atender desde cita, examen, cerrar, rechazo de edición, adenda | La cita queda «En atención» hasta completarla a mano: confirmar si es lo deseado |
| M10 Documentos | Hace falta | Subir plantilla, devolver, aprobar, nueva versión, regla por servicio | 11 formatos que no caben en su área de firma |
| M11 Consentimientos | Hace falta | Adulto; menor sin representante (rechazado) y con representante | Formatos reales aprobados |
| M12 Firmas | Completado | Representante, rechazo de testigo («No firma»), odontólogo | — |
| M13 PDF | Hace falta | Descarga y verificación | Verificar si leer dentro del visor cuenta como actividad |
| M14 Finanzas | Completado | Tarifa, gasto con comprobante y anulación, laboratorio, orden, pagos, recibo, 6 reportes y exportación | Reglas en borrador (v1.1) |
| M15 Configuración | Hace falta | Editar profesional y servicio, validar tarifa | Horarios y pantalla de datos del consultorio no existen |
| M16 Usuarios | Hace falta | Alta de auxiliar, desactivar, reactivar, restablecer, permisos, vínculo profesional | La administración no puede crear ni restablecer al odontólogo (409); D-M16-01 |
| M17 WhatsApp | Hace falta | Aviso en modo simulado hasta «entregado» | Conexión y envío reales con Meta |
| M18 Sesiones | Completado | Bloqueo de ASSISTANT por inactividad y vencimiento en servidor | Bloqueo durante un guardado |

**Total:** 8 completados, 10 con pendientes.

## Observaciones nuevas

- **D-M06-03 (a confirmar con el odontólogo):** el sistema acepta registrar caries en una superficie de una pieza marcada como ausente (201).
- **M16:** para este entorno la cuenta del odontólogo se creó directamente en la base de datos. En producción hace falta un procedimiento para crearla.
- **M13 (sin verificar):** el visor es un `iframe` y la actividad se detecta con eventos de la aplicación (`user-activity.service.ts`); una lectura larga podría terminar en bloqueo.

## Actualización del cierre (2026-12-26)

- **M02:** el panel muestra el aviso de menores sin representante. Los avisos de respuestas dependen de WhatsApp (M17): **completado** en lo demás.
- **M13:** se agregó un aviso 30 segundos antes del bloqueo, con el botón «Seguir aquí»; la regla de 5 minutos no cambia. **Completado** (falta confirmarlo leyendo un PDF real).
- **M15:** nueva pantalla «Datos del consultorio» en Administración. Faltan los horarios.
- **M16:** el administrador crea, asigna y restablece la cuenta del odontólogo con contraseña temporal de cambio obligatorio (decisión del usuario). Riesgo aceptado: quien administra puede usarla antes del cambio. Falta D-M16-01.
- **M03:** se rechazan las citas en el pasado al crear y reprogramar, con 5 minutos de margen. Falta el horario de atención (D-M03-03).
- Backend local reiniciado con V31 y V32 aplicadas.
