# Configuración de agentes — Sonrisa

Esta carpeta ya incluye la configuración de Claude Code. No hay que copiar nada desde un ZIP.

## Contenido
- `CLAUDE.md`: reglas permanentes y orquestación (fuente única; no existe copia en `.claude/`).
- `.claude/skills/odontologia-ui-ux/SKILL.md`: diseño UI/UX.
- `.claude/skills/angular-frontend/SKILL.md`: frontend Angular.
- `.claude/agents/sonnet-developer.md`: agente codificador (`model: sonnet`).
- `.claude/agents/haiku-support.md`: agente de solo lectura (`model: haiku`, herramientas `Read`, `Grep`, `Glob`).
- `.github/docs/`: especificación funcional. `v1.0` es la base aprobada; `v1.1` es un borrador pendiente de validación. No se sobrescriben entre sí.

## Estado del skill Java
**No existe todavía.** Se creará en `.claude/skills/java-backend/SKILL.md` durante la Fase 0, después de auditar el backend y definir sus convenciones. Hasta entonces los agentes no deben implementar Java sin convenciones definidas por Opus.

## Archivos privados
Datos del consultorio (contabilidad, formatos originales) **no se versionan**. Colócalos en `private-inputs/` o usa los nombres ya excluidos en `.gitignore`. Nunca los copies a documentación, pruebas ni fixtures.

## Comprobación
1. Inicia Claude Code con Opus seleccionado (`/model`). `CLAUDE.md` no cambia el modelo de la sesión principal.
2. Ejecuta `/memory` y verifica que se carga `CLAUDE.md` una sola vez.
3. Comprueba que se detectan los dos skills y los dos agentes.
4. Prueba `/odontologia-ui-ux` y `/angular-frontend`.
5. Verifica que `sonnet-developer` y `haiku-support` usan los modelos declarados, si están disponibles en tu cuenta o versión.

## Skills y agentes
Los skills son instrucciones que se cargan bajo demanda; no son modelos ni agentes. Los agentes de `.claude/agents/` son procesos delegados y declaran su modelo. Opus es el modelo de la sesión principal y orquesta.

La configuración de Claude Code cambia con frecuencia. Si una versión no reconoce un campo del frontmatter, valida la sintaxis con la documentación de esa versión antes de cambiarlo.
