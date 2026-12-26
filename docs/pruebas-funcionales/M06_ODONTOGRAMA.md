# M06. Odontograma

Fecha: 2026-12-25. HEAD `b17224d`. Rol: DENTIST (`odontologo.demo@consultorio.test`). Frontend, backend y PostgreSQL locales reales. Datos ficticios.

**Estado: PARCIAL**

## Pruebas

| ID | Prueba | Resultado |
|---|---|---|
| M06-01 | Registrar en pieza completa y en superficie | Aprobada: 201 y persiste tras recargar |
| M06-02 | Dos registros de pieza completa en la 16 (conductos y luego corona) | **Fallida**: el dibujo muestra solo la corona; conductos queda en el historial |
| M06-03 | Pieza sin ningún registro | **Fallida**: el dibujo la anuncia «sin hallazgos» y el panel dice «Sin registro» |
| M06-04 | Dentición temporal | Aprobada: piezas 51 a 85. No se registraron hallazgos en ella |

## Defectos

| ID | Prioridad | Qué pasa (pasos en la prueba citada) | Esperado | Propuesta |
|---|---|---|---|---|
| D-M06-01 | P2 | M06-02: un registro deja de verse | Ver ambos o advertirlo | Requiere decisión del odontólogo |
| D-M06-02 | P2 | M06-03: nombre accesible contradictorio | «Sin registro» | Distinguir ambos estados |

## Pendiente o no probado
Pieza ausente, temporal con datos, cambio de paciente con el panel abierto. Condiciones y símbolos sin validación clínica.

## Evidencia
Nombres accesibles y respuestas de la API descritos arriba.

## Corrección de D-M06-02 (2026-12-25)

**Estado del defecto: corregido en el árbol de trabajo, sin commit.** M06 sigue en PARCIAL y D-M06-01 sigue abierto.

**Causa raíz:** tres textos accesibles usaban «sin hallazgos» cuando no había registro: `describeTooth` (`odontogram.models.ts`), las superficies del dibujo (`odontogram.component.ts`) y las del panel (`tooth-detail.component.ts`). El modelo ya distinguía ambos casos: un «Sin hallazgos» explícito es un registro y la ausencia de registro llega vacía. No se cambió backend, API, condiciones, colores ni símbolos.

| Caso | Antes | Después |
|---|---|---|
| Pieza o superficie sin registro | «sin hallazgos» | «sin registro» |
| «Sin hallazgos» registrado | «Sin hallazgos» y marca OK | Igual |

| ID | Prueba | Resultado |
|---|---|---|
| M06-F01 | Pieza sin registro (dibujo, panel, nombre accesible) | Aprobada |
| M06-F02 | «Sin hallazgos» explícito, pieza y superficie | Aprobada |
| M06-F03 | Caries | Aprobada |
| M06-F04 | Varios registros en una pieza | Aprobada; el historial se conserva |
| M06-F05 | Cambio entre pacientes | Aprobada |
| M06-F06 | Árbol de accesibilidad | Aprobada; no se probó con un lector de pantalla real |
| M06-F07 | Persistencia y consulta tras recargar | Aprobada |

- **Antes:** 5 pruebas fallaban y 40 pasaban (odontograma).
- **Después:** frontend 1097 de 1097 y build correcto; backend `OdontogramApiTest`, `TimelineApiTest` y `VisualAuthorizationTest`, 18 de 18.
- Dos aserciones de las pruebas R5.4-A esperaban el texto antiguo y se actualizaron; el resto de R5.4-A y A2 pasa sin cambios.
- Comprobado en una aplicación aislada (puertos 4201 y 8081) con PostgreSQL desechable y datos sintéticos.

Evidencia: `evidencias/m06/M06-03` a `M06-06`.
