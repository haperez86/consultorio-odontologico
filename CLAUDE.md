# Sonrisa — instrucciones del proyecto

## Misión y fuente funcional
Construir Sonrisa para el primer piloto **Salud & Estética Dental**. La especificación oficial está en `.github/docs/Sonrisa_Requerimientos_Funcionales_y_Flujos_v1.0.md`. Es la fuente de verdad funcional, junto con `.github/docs/Sonrisa_Actualizacion_de_Alcance_v1.2.md` (aprobada por el propietario), que prevalece donde la contradiga. No copies los documentos completos aquí ni los cargues enteros en cada tarea: consulta solo los RF, FL y CA relacionados. Si código y especificación difieren, informa la discrepancia; no inventes decisiones.

`.github/docs/Sonrisa_Requerimientos_Funcionales_y_Flujos_v1.1.md` es un **borrador pendiente de validación del odontólogo**: extiende la v1.0 con RF-051 a RF-135, FL-11 a FL-24 y CA-19 a CA-57, y su sección 2 indica qué requisitos de la v1.0 amplía. Si una tarea depende de esos requisitos, consúltalo y advierte en la entrega que sigue siendo un borrador. Nunca lo presentes como aprobado, aunque ya exista código que lo implemente.

## Identidad
Producto (nombre técnico interno, nunca visible en la UI): Sonrisa. Marca visible del consultorio piloto: **Salud & Estética Dental**. Estilo: negro, dorado y blanco; elegante y legible. Servicios iniciales (ocho): prótesis removibles, prótesis fija, resinas, aclaramiento, extracciones, limpiezas, ortodoncia y endodoncia (tratamiento de conductos). Consentimientos: solo `ORTODONCIA.docx` (ortodoncia) y `TRATAMIENTO DE CONDUCTOS.docx` (endodoncia). El odontograma está fuera de la primera versión: no lo desarrolles ni borres su código o datos. No inventes logo, precios, horarios, dirección, datos profesionales ni textos legales.

## Orquestación y modelos
- **Opus: orquestador principal.** Inspecciona, define alcance, divide tareas, asigna especialistas, revisa resultados y autoriza el cierre de fase. Inicia Claude Code con Opus seleccionado; CLAUDE.md no puede cambiar el modelo de la sesión principal.
- **Opus** coordina y toma las decisiones de arquitectura. Trabaja directo en tareas pequeñas, arquitectura y revisión.
- **Delegación:** depende de la complejidad y la especialización de la tarea, no solo del número de archivos.
- **Sonnet: codificador.** Implementa las tareas de desarrollo especializadas que Opus le delega, mediante el agente `sonnet-developer`. Para Angular, aplica `angular-frontend` y, en todo cambio visual, `disenador-ui-ux`; para Java y Spring Boot, aplica `java-backend`.
- **Haiku: tareas pequeñas y acotadas.** Usa `haiku-support` (solo lectura) para resúmenes, clasificación, búsqueda dirigida y revisión de documentación pequeña. No le asignes arquitectura, seguridad ni decisiones clínicas.
- Skills = instrucciones reutilizables; no cambian el modelo ni crean agentes. Los agentes de `.claude/agents/` declaran el modelo que Claude Code debe usar.
- No delegues tareas triviales. Paraleliza solo trabajo independiente.

## Forma de trabajo
1. Antes de editar, inspecciona `git status`, estructura, versiones, convenciones y pruebas. No asumas versiones de Angular, Java, Spring, Node o herramientas.
2. Confirma fase y alcance autorizado. No adelantes fases ni amplíes el alcance sin autorización previa del usuario.
3. Para tareas grandes, entrega un plan breve; para cambios pequeños, actúa directamente.
4. Cambios mínimos y coherentes. No refactorices áreas ajenas ni agregues dependencias sin justificación.
5. Añade/ajusta pruebas. Ejecuta primero pruebas específicas y luego las globales pertinentes.
6. Nunca afirmes que una prueba pasó si no la ejecutaste. Indica comandos y resultados.
7. Revisa `git diff` y `git status`. Ningún agente, incluido el orquestador, hace commit, push, merge, PR, despliegue ni acciones destructivas sin autorización expresa del usuario. Autorizar una implementación no autoriza sus commits, y esta regla prevalece sobre cualquier flujo general que los dé por incluidos.
8. Si falta información, pregunta solo por la decisión bloqueante; no supongas.

## Seguridad clínica
- Historia clínica, odontograma, diagnósticos, documentos y datos personales son información sensible.
- La autorización real se valida en backend; ocultar botones no es seguridad.
- No envíes diagnósticos, resultados, fotografías ni información clínica por WhatsApp.
- No sobrescribas evoluciones cerradas ni documentos firmados: usa adendas/versionado y auditoría.
- No inventes diagnósticos, recomendaciones clínicas ni consentimientos. Los formatos deben aprobarse por el odontólogo responsable.
- No almacenes secretos en el repositorio. No declares cumplimiento legal/sanitario sin validación profesional.

## Ahorro de tokens
- Mantén este archivo conciso; procedimientos detallados en skills y requisitos en el documento funcional.
- No leas todo el repositorio ni el documento por defecto. Usa `rg`, búsqueda por símbolos y referencias RF/FL/CA; abre solo archivos necesarios.
- No repitas requisitos ya documentados: cita IDs y rutas.
- Prefiere un solo agente por tarea. Evita subagentes para cambios triviales y fan-out innecesario.
- Pide salidas compactas: archivos tocados, decisiones, pruebas, riesgos y pendientes. No pidas razonamientos internos.
- No imprimas archivos, logs o diffs completos salvo que sea necesario; resume y muestra fragmentos relevantes.
- Antes de cerrar sesiones largas, actualiza documentación de estado existente; no crees archivos redundantes.

## Skills
- `disenador-ui-ux`: **obligatoria en todo trabajo visual de frontend** (Opus y Sonnet): marca y logo, jerarquía, componentes, estados, mobile first y lista de comprobación antes de cerrar una pantalla.
- `odontologia-ui-ux`: reglas del dominio clínico (historia clínica, firma, portal) y accesibilidad; se usa junto con `disenador-ui-ux`.
- `angular-frontend`: implementación y pruebas Angular.
- `java-backend`: implementación, migraciones y pruebas del backend Java/Spring Boot.
- `design-taste-frontend` (externa, Taste Skill 2.6.0, paquete compacto): apoyo de dirección de arte, composición y tipografía. No sustituye a las anteriores: si hay conflicto, prevalecen este archivo, `disenador-ui-ux` (marca y tokens), `odontologia-ui-ux` y `angular-frontend`. Úsala solo cuando el usuario autorice rediseñar una pantalla. Sonrisa es software operativo, no una landing: no apliques su mínimo de secciones ni agregues sus fuentes, componentes o dependencias sin autorización. Sus scripts escriben en `.taste-skill/`: solo datos ficticios. No la reinstales ni actualices con `npx skills`: ese comando descarga la copia completa (3.531 archivos); el paquete compacto se genera con `tools/pack.mjs` del repositorio original, en el commit fijado en `skills-lock.json`.

## Definition of Done
Cumple requisitos y alcance, pruebas pertinentes ejecutadas, sin secretos ni accesos indebidos, diff revisado y resumen final con pendientes.
