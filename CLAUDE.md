# Sonrisa — instrucciones del proyecto

## Misión y fuente funcional
Construir Sonrisa para el primer piloto **Salud & Estética Dental**. La especificación oficial está en `.github/docs/Sonrisa_Requerimientos_Funcionales_y_Flujos_v1.0.md`. Es la fuente de verdad funcional. No copies el documento completo aquí ni lo cargues entero en cada tarea: consulta solo los RF, FL y CA relacionados. Si código y especificación difieren, informa la discrepancia; no inventes decisiones.

## Identidad
Producto (nombre técnico interno, nunca visible en la UI): Sonrisa. Marca visible del consultorio piloto: **Salud & Estética Dental**. Estilo: negro, dorado y blanco; elegante y legible. Servicios iniciales: prótesis removibles, prótesis fija, resinas, aclaramiento, extracciones y limpiezas. No inventes logo, precios, horarios, dirección, datos profesionales ni textos legales.

## Orquestación y modelos
- **Opus: orquestador principal.** Inspecciona, define alcance, divide tareas, asigna especialistas, revisa resultados y autoriza el cierre de fase. Inicia Claude Code con Opus seleccionado; CLAUDE.md no puede cambiar el modelo de la sesión principal.
- **Opus** trabaja directo en tareas pequeñas, arquitectura y revisión; delega a Sonnet solo implementaciones de varios archivos o funcionalidades sustanciales.
- **Sonnet: codificador.** Usa el agente `sonnet-developer` para tareas de implementación acotadas. Para Angular, aplica `angular-frontend` y, en todo cambio visual, `disenador-ui-ux`; para Java, aún no existe skill: se creará `.claude/skills/java-backend/SKILL.md` en la preparación técnica de Fase 0, tras auditar el backend.
- **Haiku: tareas livianas.** Usa `haiku-support` para resúmenes, clasificación, búsqueda dirigida y documentación pequeña. No le asignes arquitectura, seguridad ni decisiones clínicas.
- Skills = instrucciones reutilizables; no cambian el modelo ni crean agentes. Los agentes de `.claude/agents/` declaran el modelo que Claude Code debe usar.
- No delegues tareas triviales. Paraleliza solo trabajo independiente.

## Forma de trabajo
1. Antes de editar, inspecciona `git status`, estructura, versiones, convenciones y pruebas. No asumas versiones de Angular, Java, Spring, Node o herramientas.
2. Confirma fase y alcance autorizado. No adelantes fases.
3. Para tareas grandes, entrega un plan breve; para cambios pequeños, actúa directamente.
4. Cambios mínimos y coherentes. No refactorices áreas ajenas ni agregues dependencias sin justificación.
5. Añade/ajusta pruebas. Ejecuta primero pruebas específicas y luego las globales pertinentes.
6. Nunca afirmes que una prueba pasó si no la ejecutaste. Indica comandos y resultados.
7. Revisa `git diff` y `git status`. No hagas commit, push, despliegue ni acciones destructivas sin autorización.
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
- `java-backend`: pendiente de crear en Fase 0 según tecnologías y versiones reales del backend. No referenciarlo hasta que exista.

## Definition of Done
Cumple requisitos y alcance, pruebas pertinentes ejecutadas, sin secretos ni accesos indebidos, diff revisado y resumen final con pendientes.
