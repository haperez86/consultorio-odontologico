# R5.4-C. Atenciones y evoluciones: implementación

Fecha: 2026-12-28. Sin commits. Alcance aprobado: `.github/docs/Sonrisa_Actualizacion_de_Alcance_v1.2.md`.

## Flujo clínico
1. Valoración inicial: anamnesis, alergias, examen, hallazgos, diagnóstico, valoración y pronóstico.
2. Plan propuesto: procedimientos, justificación, objetivo, secuencia y sesiones; el valor pactado vive en la orden de Finanzas vinculada al ítem.
3. Respuesta del paciente: aceptado (queda quién y cuándo) o rechazado (el plan se cancela con su motivo).
4. Atención: cada sesión es un registro propio y cronológico; el procedimiento se vincula al ítem y solo lo completa la marca del profesional.
5. Cierre: inmutable; las correcciones van como adendas.

Consentimiento: se emite desde el ítem del plan con la plantilla asociada a su servicio. Aceptar el plan no lo reemplaza.

## Cambios
| Área | Cambio |
|---|---|
| Migraciones | V34 (Ortodoncia y Endodoncia), V35 (campos de atención, zona, justificación, respuesta del paciente) |
| Atención | Valoración, pronóstico, medicamentos y materiales, incidentes, respuesta del paciente; zona en procedimientos; nombre del ítem vinculado; aviso de lo que falta para cerrar |
| Plan | Justificación, zona, aceptar o rechazar (`POST …/treatment-plans/{id}/decision`) |
| Consentimientos | Un consentimiento de procedimiento pertenece a un solo servicio |
| Odontograma | Oculto en la aplicación; código, API y datos intactos |

## Pruebas
- Backend completo: 1053 pruebas, 0 fallas, 22 omitidas; las clínicas se repitieron tras el último ajuste.
- Frontend: 92 archivos sin fallas.
- Pruebas nuevas: `AttentionAndPlanDecisionApiTest`, exclusividad en `DocumentRuleApiIntegrationTest`, historia sin odontograma en `clinical-record.page.spec.ts`.
- Recorrido en navegador (Edge) en un entorno desechable con datos inventados, a 1366, 768, 390 y 360 px según la pantalla: plan con justificación, ítem con servicio y zona, aceptación, rechazo, atención con los campos nuevos (8/8 persisten tras recargar), procedimiento vinculado con zona, cierre y adenda. Sin desbordes horizontales. Capturas en `docs/pruebas-funcionales/evidencias/r5-4-c/` (no versionadas).
- Regresión de agenda, catálogo, consultorio, clínica y reglas documentales: 222 pruebas, 0 fallas, 1 omitida. Compilación del frontend correcta.
- Importación de los dos Word en el entorno desechable: ambos en borrador e íntegros (17 y 15 campos), asociados solo a su servicio; asignarlos a otro servicio devuelve 409. Los originales no cambiaron.
- Sin pruebas automáticas de interfaz para los botones de aceptar y rechazar.

## Pendientes
- Cargar `ORTODONCIA.docx` y `TRATAMIENTO DE CONDUCTOS.docx` como plantillas, asociarlas a su servicio y aprobarlas por el odontólogo (es configuración, no código).
- Si en la base existía un servicio con otro nombre para ortodoncia o endodoncia, unificarlo desde «Servicios».
- Aplicar V34 y V35 a la base local (requiere autorización).
- Del diagnóstico R5.4 siguen abiertos U-07, U-08, V-03 y V-04.
- Validación clínica de los campos y verificación normativa del texto consolidado.

## Criterios de cierre
| Criterio | Estado |
|---|---|
| Valoración inicial registrable | Cumplido |
| Plan distinto de lo realizado | Cumplido |
| Atenciones cronológicas y consultables | Cumplido |
| Sesiones ligadas al tratamiento | Cumplido |
| Cierre y adendas trazables | Cumplido |
| Consentimientos sin formatos no autorizados | Regla cumplida; falta cargar los dos formatos |
| Sin dependencia del odontograma | Cumplido |
