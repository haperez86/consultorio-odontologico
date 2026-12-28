# Sonrisa. Actualización de alcance 1.2 (2026-12-28)

Decisiones aprobadas por el propietario del proyecto. **Prevalecen sobre la versión 1.0** donde haya contradicción; la 1.0 se conserva sin cambios. La 1.1 sigue siendo un borrador pendiente de validación.

## 1. Odontograma fuera de la primera versión
- Quedan aplazados RF-024 y RF-025 y los criterios de aceptación que dependan del odontograma (cuadrantes, dentición FDI, representación gráfica, condiciones y superficies). D-M06-01 y D-M06-02 no bloquean la primera versión.
- No se elimina código, tablas ni migraciones: la sección está apagada con `ODONTOGRAM_ENABLED`.
- Cuando un procedimiento lo requiera, el diente, la arcada, el cuadrante o la zona se registran en un campo de texto. La pieza FDI sigue siendo opcional.

## 2. Alertas clínicas
Se mantienen: alergias, reacciones, antecedentes relevantes e información de consulta previa. Sin niveles de gravedad ni recomendaciones automáticas.

## 3. Planes y atenciones
- **Plan:** lo que se propone. **Atención:** una consulta realizada. **Evolución:** lo observado y hecho en ella. **Consentimiento:** evidencia de aceptación del procedimiento informado. **Finanzas:** cargos, pagos y saldos.
- Criterios de aceptación:
  - La atención permite registrar motivo, hallazgos, valoración, pronóstico, procedimientos, medicamentos, anestesia y materiales, incidentes, respuesta del paciente, indicaciones y seguimiento.
  - El plan permite justificación, objetivo, secuencia, sesiones y la respuesta del paciente (aceptación o rechazo).
  - Ni la cita, ni la firma, ni el pago, ni un cambio administrativo marcan un procedimiento como realizado.
  - Una atención cerrada no se modifica; se corrige con adendas.

## 4. Servicios y consentimientos

| Servicio | Formato de consentimiento |
|---|---|
| Prótesis removibles | — |
| Prótesis fija | — |
| Resinas | — |
| Aclaramiento dental | — |
| Extracciones | — |
| Limpiezas | — |
| Ortodoncia | `ORTODONCIA.docx` |
| Endodoncia (tratamiento de conductos) | `TRATAMIENTO DE CONDUCTOS.docx` |

- No se crean consentimientos nuevos ni se modifica el texto de los dos Word.
- Un consentimiento de procedimiento se asocia a un único servicio. Esto limita RF-057 y RF-058 para esa clase de documento.
- Los documentos ya emitidos conservan su versión.
- Si menores o representantes exigieran cambiar un formato, se documenta y se espera la aprobación clínica.

## 5. Normativa
El propietario indica como referencias las Resoluciones 1995 de 1999 y 3100 de 2019 (con la modificación transitoria de la 2313 de 2026) y el Decreto 780 de 2016; y que la 1732 de 2026 fue revocada por la 2080 de 2026. **No se ha verificado el texto consolidado** y este documento no declara cumplimiento normativo.
