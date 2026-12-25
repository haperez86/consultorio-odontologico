# R0: base visual del sistema de diseño

**Fecha:** 23/12/2026. **Estado:** implementado en local, sin commit, pendiente de revisión y aprobación.
**Base:** `docs/ux/C2-DIAGNOSTICO_VISUAL_SONRISA.md` (dirección «Agenda de trabajo», aprobada el 23/12/2026).

## 1. Resumen de R0

- La raíz pasa a `font-size: 100%`: 1 rem vuelve a ser 16 px.
- Los colores aprobados están en `frontend/src/styles.scss`, junto con una única fuente de tonos de estado (`.tone-*`) para insignias, Día, Semana y Mes.
- Todos los estados de cita tienen color, icono y texto propios, con contraste mínimo de 4,5:1. El dorado ya no representa ningún estado.
- No quedan clases `sn-*` ni variables `--sn-*` sin definir.
- Los símbolos tipográficos usados como iconos se reemplazaron por el componente `sn-icon` existente.
- No se modificó backend, permisos, firma, configuración de WhatsApp, filtros ni estados operativos. No se inició R1.

## 2. Archivos modificados

71 archivos, todos en `frontend/src`. Ninguno creado, eliminado ni de pruebas.

| Grupo | Archivos |
|---|---|
| Sistema de diseño | `styles.scss`; `shared/ui`: `icon`, `status-badge`, `state-message`, `sheet` |
| Navegación | `shell.component` (`.html`, `.scss`): icono del menú de usuario y tamaño de etiqueta en tableta |
| Agenda | `agenda.models.ts` (solo tonos), `agenda.page`, `calendar-grid`, `calendar-month`, `appointment-card`, `appointment-detail` |
| Panel | `dashboard.page.scss` (color de un borde) |
| Clínica | `clinical/core`, `diagnoses`, `odontogram`, `orthodontics`, `plans`: iconos y color de bordes |
| Documentos | catálogo, plantillas, reglas, revisión, documentos del paciente |
| Finanzas | cuenta, configuración, gastos, laboratorios, órdenes, reportes: enlace «Volver» |
| Otros | `admin/roles.page`, `admin/users.page`, `messaging` (3), `services.page`, `patient-detail.page.html` |

**Cruce con F1 y F2.** Tres archivos ya tenían cambios de seguridad y R0 también los toca: `admin/users.page.ts`, `document-detail.page.html` y `document-detail.page.ts`. En ellos solo cambian clases, variables, iconos y la importación del icono. Conviene separarlos con cuidado al preparar los commits.

## 3. Tokens creados o actualizados

| Token | Valor | Acción |
|---|---|---|
| `--sn-surface`, `--sn-surface-2` | `#F7F6F3`, `#EFEDE8` | Actualizados |
| `--sn-border`, `--sn-border-strong` | `#DEDAD2`, `#857E70` | Actualizados |
| `--sn-text-muted` | `#57524A` | Actualizado |
| Negro, dorados, blanco, texto y foco | Valores aprobados | Ya coincidían |
| `--sn-scheduled`, `--sn-scheduled-bg` | `#3F4A5A`, `#EEF1F5` | Nuevos |
| `--sn-reception`, `--sn-reception-bg` | `#0F5E6B`, `#E3F3F5` | Nuevos |

Las clases `.tone-*` solo definen `--tone-fg`, `--tone-bg` y `--tone-line`. Cada componente las consume, sin repetir colores. También pasaron a ser globales `.sn-check` y `.sn-notice--ok`, que se usaban fuera del componente que las definía. Inter se mantiene.

## 4. Problemas visuales corregidos

**Contraste del texto de estado**

| Estado | Antes | Después |
|---|---|---|
| Programada | 2,17:1 | 7,93:1 |
| Completada | 3,19:1 | 6,62:1 |
| Pendiente de confirmación | — | 6,78:1 |
| Confirmada | — | 5,84:1 |
| En recepción | — | 6,50:1 |
| En atención | — | 7,41:1 |
| Cancelada | — | 6,81:1 |
| Reprogramada | — | 7,75:1 |
| No asistió | — | 7,78:1 |

«—»: valor anterior no incluido en esta comparación.

**Desajustes causados por la nueva escala, detectados en las capturas y corregidos**

| Pantalla | Problema | Corrección |
|---|---|---|
| Agenda Día y Semana | Los renglones de las citas se comprimían y cortaban las letras; en 768 px se cortaba la hora | Texto del bloque a 12 px, sin compresión. La altura por hora no cambia |
| Agenda 320 px | El campo de fecha ocultaba parte del año | Menos relleno y separación en la barra de fecha |
| Agenda | Las flechas de fecha quedaron demasiado grandes | Tamaño de icono normal |
| Servicios y Plantillas, 320 px | Desborde horizontal de 16 px | Ancho mínimo de tarjeta limitado al contenedor |
| WhatsApp, historial a 1440 px | La tabla no cabía en su contenedor | La tabla aparece desde 1520 px; por debajo se usan las tarjetas existentes |

Además: el texto más pequeño pasa de 10,3 px a 12 px, los bordes decorativos dorados de las filas son neutros y el icono de estado neutro es visible.

## 5. Capturas antes y después

- Antes: `docs/ux/capturas-c2/` (88 imágenes). Después: `docs/ux/capturas-r0/` (101 imágenes, mismos nombres `pantalla-ancho.webp`).
- Anchos: 320, 375, 768, 1024 y 1440 px. Se añadió el inicio de sesión, que no tiene imagen anterior (además a 360 px).
- Interfaz real servida por la aplicación que ya estaba en ejecución, con respuestas de API sintéticas. Ninguna escritura ni dato real.

Comparaciones recomendadas: `agenda-semana-768`, `agenda-dia-1440`, `agenda-mes-375`, `panel-768`, `servicios-320` y `whatsapp-1440`.

| Medición sobre las 101 capturas | Resultado |
|---|---|
| Desborde horizontal de página | 0 |
| Textos con contraste menor de 4,5:1 | 0 |
| Textos recortados detectados | 0 |
| Texto más pequeño | 12 px |

Se comprobó que las mediciones detectan fallos: al provocar a propósito un texto grande y dorado en la agenda, se señalaron el recorte y el bajo contraste. Los puntos suspensivos en nombres largos son intencionales y no se cuentan como recorte.

**Limitaciones.** Emulación de Chrome, no dispositivos físicos ni Safari. No se probó con lector de pantalla, con el rol auxiliar ni contra el backend real. Las pantallas internas de historia clínica, odontograma, órdenes, laboratorios y revisión de plantillas recibieron cambios de iconos o bordes, pero no tienen captura. Se revisó visualmente una selección de imágenes; el resto se validó con las mediciones.

## 6. Resultado de las pruebas frontend

`npx ng test --no-watch`: **65 archivos y 594 pruebas aprobadas**, igual que antes de R0. No se modificó ninguna prueba. No se ejecutaron pruebas de backend.

## 7. Resultado del build

`npx ng build`: **correcto** (salida fuera del repositorio). Carga inicial: 324,17 kB.

Dos avisos de presupuesto de estilos (límite de aviso 4 kB, de error 8 kB): `agenda.page.scss` 4,12 kB y `calendar-grid.component.scss` 4,83 kB. No se compiló la versión anterior para compararlos; el tamaño de ambos archivos fuente es prácticamente el mismo que antes de R0.

## 8. Problemas pendientes

- Las citas de 30 y 45 minutos muestran el estado con icono y color, sin texto visible; el texto está en la etiqueta accesible. En Semana a 768 px, las de 30 minutos tampoco muestran el nombre. Requiere cambiar la composición (R3).
- «Mostrar canceladas» sigue ocultando inasistencias y reprogramadas (decisión aprobada, R3).
- En escritorio hay controles de menos de 44 px de alto, por ejemplo la navegación (42 px).
- El foco sobre negro (`#0B57D0`) alcanza 3,12:1: cumple el mínimo de 3:1 con poco margen.
- El aviso de simulación de WhatsApp sigue en rojo, aunque es informativo.
- Hay iconos repetidos en la navegación y bordes dorados aislados (R1).
- Los colores propios del odontograma no se tocaron por su significado clínico.

## 9. Estado de Git antes y después

| | Antes | Después |
|---|---|---|
| Rama y HEAD | `feat/documents-professional-link`, `bfea902` | Sin cambios |
| Archivos modificados | 28 | 96 |
| Entradas sin seguimiento | 18 | 17 |
| Preparados para commit | 0 | 0 |

Sin commits, push, merge ni PR. No se reiniciaron servicios.

**Aviso sobre `.gitignore`.** Durante R0 apareció una línea `ux` (07:43) que no agregó ningún comando de esta etapa. Hace que Git ignore `docs/ux/`: por eso hay una entrada menos sin seguimiento, y este informe y las capturas no aparecerán en `git status`. Una línea `.claude/`, aparecida antes, tiene el mismo efecto sobre los archivos nuevos de esa carpeta. No se corrigió porque esta etapa no autoriza modificar ese archivo.

## 10. Resultado de Engram

Proyecto `consultorio-odontologico`: la propuesta C2 quedó marcada como aprobada y R0 se registró en `sonrisa/r0-base-visual`, con lo implementado separado de lo pendiente.
