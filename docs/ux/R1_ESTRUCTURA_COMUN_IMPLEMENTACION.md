# R1: estructura común, navegación y componentes visuales

**Fecha:** 23/12/2026. **Estado:** implementado y validado en local, sin commit, pendiente de revisión y aprobación.
**Base:** `docs/ux/C2-DIAGNOSTICO_VISUAL_SONRISA.md` y `docs/ux/R0_BASE_VISUAL_IMPLEMENTACION.md`.

## 1. Resumen ejecutivo

- La navegación se agrupa en Día a día, Gestión y Configuración. En móvil, «Más» queda marcado cuando la sección abierta está dentro de esa hoja.
- Avisos, pestañas, barra de filtros y fila de cita tienen ahora un componente común en `shared/ui`. Los botones, insignias y estados vacíos existentes se completaron.
- El rojo relleno queda reservado para confirmar acciones destructivas. La simulación de WhatsApp se muestra como información, en azul.
- Los controles miden al menos 44 px de alto, salvo los bloques del calendario (sección 8).
- No cambiaron rutas, permisos, reglas de negocio, backend, firma, envío de WhatsApp ni procesos financieros. No se inició R2 ni R3.

## 2. Archivos modificados

49 archivos modificados y 6 nuevos en `frontend/src`, además de `.gitignore`, este informe y `docs/ux/capturas-r1/`. Ninguno eliminado.

| Grupo | Archivos |
|---|---|
| Nuevos | `shared/ui/`: `notice`, `tabs`, `filter-bar`, `appointment-row` y `shared-patterns.spec.ts`; `features/agenda/appointment-row.ts` |
| Sistema de diseño | `styles.scss`; `shared/ui/`: `icon`, `status-badge`, `state-message` |
| Navegación | `shell.component` (`.ts`, `.html`, `.scss`, `.spec.ts`), `no-access.page`, `not-found.page` |
| Pantallas que adoptan los componentes | Panel, Pacientes, ficha del paciente, historia clínica, Documentos, Finanzas (gastos, reportes, órdenes, laboratorios), Servicios, Profesionales, Administración, WhatsApp, Agenda (vacío, avisos y botones) |

## 3. Reglas de Git corregidas

`.gitignore` excluía `.claude/` y `ux` completos, y con ellos los agentes, las skills y esta documentación.

| Situación | Rutas |
|---|---|
| Ahora versionables | `.claude/agents/`, `.claude/skills/`, `skills-lock.json`, `docs/ux/` |
| Siguen ignoradas | `.claude/settings.local.json`, `.claude/*.local.*`, `.claude/worktrees/`, cachés y `node_modules` de `.claude/`, `CLAUDE.local.md`, `.env`, `.env.local`, `.taste-skill/` |

Comprobado con `git status` y `git check-ignore -v`. No se preparó ningún archivo para commit.

## 4. Componentes compartidos

| Componente | Qué resuelve | Dónde se usa ya |
|---|---|---|
| `sn-notice`, `.sn-notice`, `.sn-alert` | Un aspecto y cuatro tonos con icono: información, éxito, advertencia y error. Admite una acción | Panel, WhatsApp, detalle de cita; el estilo alcanza a todos los avisos existentes |
| `sn-tabs` | Subrayado, flechas, Inicio y Fin; desplazamiento contenido si no caben | Historia clínica, reportes financieros |
| `sn-filter-bar` | Filtros en línea desde 768 px; en móvil, «Filtros (n)» abre una hoja y conserva los valores | Pacientes, Documentos, gastos, reportes |
| `sn-appointment-row` | Hora, paciente, servicio, estado, respuesta del paciente y acción; dos densidades; se adapta al ancho de su contenedor sin ocultar datos | Citas de la ficha del paciente |
| `sn-state` | Admite motivo y acción en el estado vacío | Pantallas principales |
| `sn-status-badge` | Nuevo tono `info`; los tonos de R0 no cambian | Estado de simulación de WhatsApp |

**Botones.** Principal dorado, secundario con borde, terciario de texto (`.sn-btn--text`) y destructivo rojo. Las acciones destructivas que ya pedían confirmación ahora la muestran en rojo. No se agregaron ni quitaron confirmaciones.

**Filtros.** El número cuenta los filtros aplicados que difieren de los valores iniciales. Los criterios de búsqueda no cambiaron.

**Estados vacíos.** Las acciones ofrecidas ya existían y respetan los permisos. En Pacientes y Documentos, «Quitar búsqueda y filtros» solo restablece los valores iniciales.

## 5. Cambios de navegación

| Grupo | Secciones |
|---|---|
| Día a día | Panel, Agenda, Pacientes |
| Gestión | Finanzas, Documentos, Servicios |
| Configuración | Profesionales, Administración, WhatsApp |

- **Escritorio:** grupos con título visible. **Tableta:** barra compacta con separadores; el título queda disponible para lectores de pantalla.
- **Móvil:** Panel, Agenda, Pacientes y «Más», que abre los mismos grupos y «Tu cuenta».
- Cada sección tiene un icono distinto. Un grupo sin secciones permitidas no se muestra.
- El detalle de una cita (`/citas/…`) marca ahora «Agenda»; antes no marcaba ninguna sección.
- El foco del teclado sobre fondo negro es dorado, con contraste 10,68:1.

## 6. Capturas antes y después

**Antes:** `docs/ux/capturas-r0/`. **Después:** `docs/ux/capturas-r1/` (147 imágenes). El nombre es `<pantalla>-<ancho>.webp`, con anchos de 320, 375, 768, 1024 y 1440 px.

| Pantalla | Comparar en ambas carpetas |
|---|---|
| Los nueve módulos | `panel`, `agenda-dia` / `semana` / `mes` / `lista`, `pacientes`, `finanzas`, `documentos-catalogo`, `servicios`, `profesionales`, `administracion`, `whatsapp` |
| Menú «Más» | `int-menu-mas` |
| Reportes con pestañas y filtros | `finanzas-reportes` |

Solo existen en R1, sin imagen anterior equivalente: `int-mas-finanzas`, `int-filtros-pacientes`, `int-filtros-reportes`, `int-destructivo`, `int-vacio-catalogo`, `vacio-laboratorios`, `finanzas-gastos`, `ficha-paciente`, `historia-clinica` y `aux-int-menu-mas` (usuario con permisos reducidos).

Las imágenes usan la aplicación en ejecución con respuestas simuladas y datos ficticios. No se leyó ni escribió información real.

## 7. Pruebas y build

| Comprobación | Resultado |
|---|---|
| `npx ng test --no-watch` | 66 archivos y 602 pruebas aprobadas (R0: 65 y 594) |
| `npx ng build` | Correcto. Dos avisos de tamaño que ya existían: `calendar-grid` 4,83 kB y `agenda.page` 4,10 kB |
| Desborde horizontal de página | 0 en 145 capturas |
| Texto con contraste menor de 4,5:1 | 0 detectado |
| Texto cortado o menor de 12 px | 0 |
| Contraste de avisos y botones | Entre 5,84:1 y 9,85:1 |
| Sección activa | Correcta en todas las pantallas capturadas |
| Permisos reducidos | Solo aparecen las secciones permitidas |

Ninguna prueba existente se modificó. Se agregaron ocho: tres de navegación y cinco de componentes compartidos.

**Límites de la validación.** No se probó con lector de pantalla ni en un teléfono físico. La medición de tamaños y contraste cubre lo visible en cada captura, no todos los diálogos. No se ejecutaron pruebas de backend, porque no cambió.

## 8. Problemas pendientes

| Pendiente | Etapa |
|---|---|
| Adoptar `sn-appointment-row` en el Panel y revisar su composición | R2 |
| Adoptar `sn-appointment-row` y `sn-filter-bar` en Agenda, con las reglas de filtros ya aprobadas | R3 |
| Bloques de citas cortas (32 px de alto) y días del calendario móvil (32 × 32 px): menores de 44 px por la escala del calendario | R3 |
| «Filtrar» en dorado compite con la acción principal en gastos y reportes | R5 |
| Activar o desactivar categorías, medios de pago y laboratorios no pide confirmación. Agregarla cambia el comportamiento y requiere decisión | Por decidir |
| En reportes, el filtro ocupa dos líneas a 1024 px por la cantidad de campos | R5 |
| La pantalla pública de firma no se modificó, pero hereda el estilo común de avisos y botones; no se capturó | Revisión visual |

## 9. Estado de Engram

Se guarda en el proyecto `consultorio-odontologico`, tema `sonrisa/r1-estructura-comun`, con lo implementado y lo pendiente por separado. Se corrige además la nota de R0 sobre `.gitignore`.

## 10. Estado de Git

- Rama `feat/documents-professional-link`, HEAD `bfea902`, sin cambios preparados.
- Sin commits, push, merge ni PR.
- Los 38 archivos modificados o nuevos fuera de `frontend/src` que ya existían antes de R1 conservan su contenido, comprobado por hash. Solo cambió `.gitignore`.
- Los servicios locales no se reiniciaron.
