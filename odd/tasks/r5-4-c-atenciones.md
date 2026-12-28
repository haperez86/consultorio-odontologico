# R5.4-C: atenciones, evoluciones, planes y alcance de la primera versión

Rama `feat/documents-professional-link`. Sin commits, sin push y sin tocar la base local (instrucción del propietario). Pruebas: `./mvnw test`, `ng test`.

## Specs
- S1 «Excluir el odontograma de la primera versión»; «No eliminar código, tablas ni migraciones existentes de forma destructiva»; «No crear dependencias obligatorias del odontograma en planes y atenciones».
- S2 Ocho servicios: se agregan «Ortodoncia» y «Endodoncia (tratamiento de conductos)».
- S3 «asociar cada uno de los dos formatos exclusivamente al servicio correspondiente»; sin consentimientos nuevos ni cambios al texto.
- S4 Atención: «Evaluación y hallazgos», «Diagnóstico o valoración clínica», «Medicamentos, anestesia y materiales», «Incidentes o complicaciones», «Respuesta del paciente», «Indicaciones y seguimiento»; pronóstico «cuando corresponda».
- S5 Plan: «Justificación clínica o diagnóstico relacionado», «Aceptación o rechazo», «sesiones pendientes y las realizadas». Sin estados nuevos.
- S6 «campos específicos para registrar diente, arcada, cuadrante o zona anatómica», sin gráfico dental.
- S7 Alertas clínicas: se mantienen como están.
- S8 Documentación de alcance versionada (sin sobrescribir la 1.0) e informe `docs/ux/R5_4_C_ATENCIONES_Y_EVOLUCIONES_IMPLEMENTACION.md`.

## Tasks
- T1 S2 servicios (V34), inline
- T2 S3 exclusividad de consentimientos, inline
- T3 S4, S6 campos de atención y zona (V35), inline
- T4 S5 plan: justificación, decisión del paciente, sesiones, inline
- T5 S1 retirar odontograma de pantallas, inline
- T6 U-01 y U-05 (condición de cierre visible; nombrar el ítem del plan), inline
- T7 S8 documentación, inline

## Log
- L1 2026-12-28: el propietario pegó «SONRISA — DECISIONES DEFINITIVAS DE ALCANCE Y CONTINUIDAD R5.4-C» y la actualización de ocho servicios con ORTODONCIA.docx y TRATAMIENTO DE CONDUCTOS.docx. S1–S8 la resumen; las citas entre comillas son literales.
- 2026-12-28: T1-T7 hechas sin commit. Odontograma tras ODONTOGRAM_ENABLED (apagado). Backend 1053/0 (22 omitidas), frontend 92 archivos sin fallas. Base local sin V34/V35. Falta: cargar los dos Word como plantillas y revisión visual.
