# Manual paso a paso — Documentos y firmas (V16 + H-03)

Marca: **Chrome** = comprobado con capturas en la interfaz real; **Automatizado** = solo con pruebas o API (sin captura).

1. **Vincular al odontólogo con su perfil profesional** (administrador, menú «Profesionales») — Chrome (H-02). Sin vínculo verificado no se puede crear ni emitir.
2. **Subir el formato** (Documentos → plantilla): subir el DOCX con su código (p. ej. CONDUCTOS). — Automatizado/API (la subida real de los formatos se hizo por API; la pantalla de revisión se vio en Chrome).
3. **Definir firmantes** de la versión: paciente, odontólogo/ortodoncista (obligatorios) y testigo (opcional). — API; pantalla de «Firmantes» en Chrome.
4. **Aprobar** (odontólogo con permiso de aprobar). Si falta el área de firma de un firmante obligatorio, la aprobación se bloquea y el mensaje dice quién necesita un área — Chrome.
5. **Crear el documento** del paciente: elegir formato y participantes. Si el paciente es menor, indicar su representante legal. Si el formato no tiene área para un participante elegido, se rechaza — Automatizado.
6. **Completar campos manuales y emitir.** Los datos del profesional salen del perfil verificado — Chrome (H-01).
7. **Firmar en persona** (botón de cada participante): testigo, odontólogo/ortodoncista (con su sesión) y paciente o representante; marcar las dos declaraciones y dibujar el trazo — Chrome.
8. **Cerrar**: se cierra solo cuando firman todos los obligatorios; si falta el testigo opcional, usar «Cerrar como firmado» — Chrome. Con firmas obligatorias pendientes no cierra — Automatizado/API.
9. **PDF e integridad**: «Descargar PDF firmado», «Descargar PDF emitido», «Verificar integridad» — Chrome (verificación); descarga comprobada por API.
10. **Qué mirar en el PDF**: cada columna (paciente o representante / profesional / testigo) lleva su firma, nombre, documento, registro y fecha; el espacio del participante ausente queda vacío.

Limitaciones vigentes: ver sección 15.9 del informe (H-04 a H-06).
