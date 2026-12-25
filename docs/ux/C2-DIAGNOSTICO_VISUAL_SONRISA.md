# C2 · Diagnóstico visual y propuesta de diseño

**Producto:** Salud & Estética Dental · **Fecha:** 23 de diciembre de 2026 · **Rama:** `feat/documents-professional-link` (`bfea902` más cambios locales sin commit)

> **Estado: propuesta pendiente de aprobación.** No se modificó ninguna pantalla, estilo, servicio ni dato. Nada de lo descrito en las secciones 5 a 11 está implementado.

## 1. Resumen ejecutivo

La interfaz tiene una base sana: tokens propios, componentes compartidos, marca bien aplicada y ningún desborde horizontal de página en las capturas. **No necesita empezar de cero.** Necesita corregir la base y ordenar la jerarquía.

Los cinco hallazgos que más afectan el uso diario:

1. **Todo se ve un 6 % más pequeño de lo previsto.** `html` tiene `font-size: 0.9375rem`, así que cada `rem` equivale a 15 px y no a 16. El texto de 12 px se muestra a 11,25 y los botones táctiles de 44 px miden 41.
2. **La agenda oculta datos esenciales.** En la semana a 768 px, las citas de 30 minutos muestran la hora pero no el paciente. Día, Semana y Mes tampoco muestran si el paciente confirmó o rechazó.
3. **«Mostrar canceladas» también esconde inasistencias y reprogramadas**, sin avisarlo.
4. **El dorado perdió significado.** Es a la vez acción principal, borde de todas las filas, estado «Programada», día actual y enlace. En la agenda, «Programada» tiene un contraste de 2,17:1, cuando el mínimo es 4,5:1.
5. **El Panel dedica la primera pantalla del móvil a avisos y contadores.** La agenda del día empieza cerca del borde inferior y no se ven las respuestas de los pacientes.

**Dirección propuesta: «Agenda de trabajo».** Navegación negra, área de trabajo clara y neutra, filas continuas en lugar de tarjetas apiladas, dorado reservado para la marca y la acción principal, y estados con color, icono y texto propios.

**Orden recomendado:** base visual → navegación y componentes → Panel → Agenda → resto de módulos.

### Cómo se obtuvo la evidencia

- Se abrió la aplicación que ya estaba en ejecución (`localhost:4200`) con Chrome local sin interfaz, a 320, 375, 768, 1024 y 1440 px.
- **Todas las llamadas a `/api` se interceptaron y se respondieron con datos sintéticos.** La interfaz es la real; los datos no. Ninguna solicitud de API llegó al backend y no hubo escrituras.
- El usuario simulado reúne los permisos de administrador y odontólogo, para ver todos los módulos. No se evaluó la vista de un auxiliar.
- Las medidas de texto, altura y desborde se tomaron en el navegador. El contraste se calculó con la fórmula de WCAG.
- Para Safari de iOS, teclado en pantalla, lector de pantalla y dispositivos físicos **no hay verificación**.

Hay 88 capturas en [`capturas-c2/`](capturas-c2/), con nombre `<pantalla>-<ancho>.webp`. Los nombres «Ejemplo», «Prueba», «Muestra», «Ficticia» y «Demostración» son inventados.

## 2. Diagnóstico de los nueve módulos

### Resumen comparativo

| Módulo | Lo que funciona | Problema principal | Prioridad |
|---|---|---|---|
| Panel | Acciones claras, próxima cita visible | Los avisos y contadores desplazan el trabajo del día | Alta |
| Agenda | Cuatro vistas, arrastre con confirmación | Oculta paciente, confirmación e inasistencias | Alta |
| Pacientes | Tabla clara, paso a tarjetas en móvil | Estado «Activo» repetido; enlaces de 17–19 px de alto | Media |
| Documentos | Estados completos con icono y texto | El menú lleva a plantillas, no a documentos de pacientes | Media |
| Profesionales | Explica qué dato falta y su consecuencia | Cinco acciones con peso similar por tarjeta | Baja |
| Finanzas | Separa acordado, recibido y pendiente | Seis saldos iguales; el pendiente no destaca | Media |
| Administración | Acciones y estados correctos | Estilo distinto al resto por tokens inexistentes | Media |
| WhatsApp | Distingue simulación de envío real | Página de 3.847 px a 375 px de ancho; aviso normal en rojo | Media |
| Servicios | Datos completos y alineados en escritorio | Tabla solo desde 1400 px | Baja |

### Matriz por criterio

✔ correcto · ◐ mejorable · ✖ problema

| Criterio | Panel | Agenda | Pac. | Doc. | Prof. | Fin. | Admin. | WhatsApp | Serv. |
|---|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|
| Encabezado y títulos | ◐ | ✔ | ✔ | ✔ | ◐ | ✔ | ✖ | ✖ | ✔ |
| Paleta y significado del color | ✖ | ✖ | ✔ | ✔ | ✔ | ◐ | ✔ | ✖ | ✔ |
| Tamaño de texto | ◐ | ✖ | ◐ | ◐ | ◐ | ◐ | ◐ | ◐ | ◐ |
| Botones y enlaces | ◐ | ✔ | ✖ | ◐ | ◐ | ◐ | ◐ | ◐ | ◐ |
| Formularios y validación | — | ◐ | ◐ | ◐ | ✔ | ◐ | ◐ | ✖ | ◐ |
| Tablas y listas | ✖ | ◐ | ✔ | ◐ | ✔ | ✖ | ◐ | ◐ | ◐ |
| Filtros | ✖ | ✖ | ✔ | ✔ | — | ✖ | — | ✔ | ✔ |
| Ventanas de diálogo | — | ◐ | ✔ | ✔ | ✔ | ✔ | ✔ | ◐ | ✔ |
| Estados vacíos | ◐ | ◐ | ◐ | ◐ | ◐ | ◐ | ◐ | ◐ | ◐ |
| Etiquetas de estado | ◐ | ✖ | ◐ | ✔ | ✔ | ◐ | ✔ | ✔ | ◐ |
| Espacios, bordes y sombras | ✖ | ✔ | ✔ | ✔ | ✔ | ✖ | ✖ | ◐ | ✔ |
| Adaptación a pantallas | ◐ | ✖ | ✔ | ◐ | ✔ | ◐ | ✔ | ✖ | ◐ |

*Los formularios y diálogos se evaluaron por código, salvo el resumen, la reprogramación y el menú «Más», que también se capturaron. Los estados vacíos y los mensajes de validación no se capturaron.*

### Detalle por módulo

**Navegación (común).** Nueve opciones sin agrupar, con el trabajo diario mezclado con la configuración. Hay tres iconos repetidos o ambiguos: Pacientes y Profesionales usan el mismo, Finanzas y Servicios también, y WhatsApp usa un portapapeles. A 768 px los rótulos miden 10,3 px. En móvil, dentro de Finanzas o WhatsApp ninguna opción inferior queda marcada. [Menú «Más»](capturas-c2/int-menu-mas-375.webp).

**Panel.** [1440](capturas-c2/panel-1440.webp) · [768](capturas-c2/panel-768.webp) · [375](capturas-c2/panel-375.webp)
- Cada cita es una caja con borde dorado dentro de otra caja con borde y sombra.
- «Pendientes de confirmar: 5» abarca todas las fechas futuras y está junto a «Citas de hoy: 10». La diferencia de alcance no se indica.
- «Ver citas» abre la lista general, no las bloqueadas. «Ver pacientes» abre todos, no los menores afectados.
- Una cita con «Paciente rechazó» aparece solo como «Pendiente de confirmación».
- A 375 px la página mide 2.361 px de alto.

**Agenda.** [Día](capturas-c2/agenda-dia-1440.webp) · [Semana](capturas-c2/agenda-semana-1440.webp) · [Mes](capturas-c2/agenda-mes-1024.webp) · [Lista](capturas-c2/agenda-lista-1440.webp) · [Semana 768](capturas-c2/agenda-semana-768.webp) · [Día 320](capturas-c2/agenda-dia-320.webp)
- En las citas de 60 minutos se corta la parte inferior del texto.
- Las citas de hasta 50 minutos omiten servicio y estado; solo queda el color.
- «Confirmada», «En recepción» y «En atención» comparten el mismo verde y el mismo icono.
- No hay filtro por estado, aunque el backend lo admite.
- El [resumen de la cita](capturas-c2/int-resumen-cita-1440.webp) no muestra la respuesta del paciente ni permite cancelar; sí la muestra el [detalle](capturas-c2/int-detalle-cita-1024.webp).
- La agenda usa 24 horas («15:00») y el detalle mezcla «15:00» con «9:00 a. m.».
- Reprogramar desde el teclado no muestra las franjas ocupadas; el conflicto aparece al guardar.
- A 320 px la fecha se corta y el botón flotante tapa parte de la agenda.

**Pacientes.** [1440](capturas-c2/pacientes-1440.webp) · [320](capturas-c2/pacientes-320.webp). Es la pantalla mejor resuelta y sirve de referencia. En móvil, el nombre y el teléfono son enlaces de 17–19 px de alto, difíciles de tocar. Con el filtro «Activos», repetir «Activo» en cada fila no informa.

**Documentos.** [Catálogo 1024](capturas-c2/documentos-catalogo-1024.webp) · [Paciente 1024](capturas-c2/documentos-paciente-1024.webp). «Documentos» abre «Plantillas documentales»; los documentos de un paciente están en su ficha. El catálogo pasa a tabla solo a partir de 1200 px. La lista del paciente no dice su nombre en el encabezado.

**Profesionales.** [1440](capturas-c2/profesionales-1440.webp). Cumple su función. «Desvincular» y «Desactivar» deberían ir en un menú secundario.

**Finanzas.** [Inicio](capturas-c2/finanzas-1440.webp) · [Cuenta](capturas-c2/finanzas-cuenta-1440.webp) · [Reportes 375](capturas-c2/finanzas-reportes-375.webp)
- El inicio es un segundo menú sin información propia.
- En la cuenta, el saldo pendiente pesa lo mismo que «Devuelto: $ 0». Las órdenes son cajas dentro de cajas y sus importes no quedan alineados.
- En reportes, la acción dorada es «Filtrar» y las pestañas parecen botones. En móvil hay que pasar más de una pantalla de filtros antes de ver una cifra.

**Administración.** [1440](capturas-c2/administracion-1440.webp). Las tarjetas salen con esquinas rectas y los textos secundarios en color principal, porque usan `--sn-radius-md`, `--sn-bg` y `.sn-muted`, que no existen.

**WhatsApp.** [1440](capturas-c2/whatsapp-1440.webp) · [375](capturas-c2/whatsapp-375.webp)
- El aviso de simulación, que es el estado normal actual, usa el rojo de error.
- Conexión técnica, preferencias, plantillas e historial comparten una sola página: 4.368 px de alto a 320.
- Se muestran «1440 minutos antes» y «720 minutos» en lugar de 24 y 12 horas.
- El historial es una tabla solo desde 1400 px.

**Servicios.** [1440](capturas-c2/servicios-1440.webp) · [1024](capturas-c2/servicios-1024.webp). La tabla es buena, pero a 1024 px se cambia por tarjetas que muestran cuatro servicios y ocupan toda la altura.

## 3. Problemas visuales encontrados

Solo se incluyen problemas con efecto comprobable en lectura, uso o coherencia.

### Críticos: esconden información o impiden leerla

| ID | Problema | Evidencia |
|---|---|---|
| P-01 | La raíz tipográfica reduce toda la interfaz a 15/16 | `styles.scss:119-124`; medido: 14,06 px en lugar de 15 y 41 px en lugar de 44 |
| P-02 | Citas de 30 min sin nombre del paciente en Semana | `agenda-semana-768` |
| P-03 | El filtro «canceladas» oculta también inasistencias y reprogramadas | `calendar-grid.component.ts:265-266` y `calendar-month.component.ts:72` |
| P-04 | La respuesta del paciente no aparece en Día, Semana, Mes, resumen ni Panel | `agenda.page.html`, `dashboard.page.html` |
| P-05 | «Programada» a 2,17:1 y «Completada» a 3,19:1 en la agenda | Medición de color |

### Importantes: hacen más lento el trabajo

| ID | Problema | Evidencia |
|---|---|---|
| P-06 | El dorado tiene cinco significados | Panel, Agenda, Finanzas |
| P-07 | Tres estados de cita comparten color e icono | `agenda.models.ts`, `STATUS_TONES` |
| P-08 | Cajas dentro de cajas | Panel, cuenta del paciente, WhatsApp |
| P-09 | Avisos del Panel que no llevan a los casos afectados | `dashboard.page.html:37,49` |
| P-10 | Texto de 10,3 a 11,3 px en navegación, agenda y tablas | Medición en 15 pantallas |
| P-11 | Objetivos táctiles de 17 a 41 px en móvil | Medición en 320 y 375 |
| P-12 | Las tablas aparecen a 768, 1200 o 1400 px según el módulo | Pacientes, Documentos, WhatsApp y Servicios |
| P-13 | Texto cortado en citas de una hora | `agenda-dia-*` |

### Coherencia y mantenimiento

| ID | Problema | Evidencia |
|---|---|---|
| P-14 | Tokens y clases usados sin definir: `--sn-radius-md`, `--sn-bg`, `.sn-muted`, `.sn-input`, `.sn-actions`, `.sn-btn--primary` | Administración, WhatsApp, historia clínica |
| P-15 | Iconos repetidos en la navegación | `shell.component.ts:26-35` |
| P-16 | Símbolos tipográficos como iconos (`⏳ ⚠ ∅ ✕ ‹ › ▴ ✔`), distintos según el dispositivo | `state-message`, `sheet`, agenda |
| P-17 | Colores fijos duplicados en las dos vistas de calendario | `calendar-grid`, `calendar-month` |
| P-18 | Ocho anchos de corte en lugar de los dos acordados | Búsqueda en estilos |
| P-19 | Estados vacíos que informan pero no ofrecen un siguiente paso | `sn-state` solo tiene acción en errores |
| P-20 | El icono del tono neutro es un punto casi invisible | `sn-status-badge` |

## 4. Referencias de dirección de arte

Se usaron las direcciones de Taste Skill 2.6.0 para herramientas de trabajo. Son relaciones de composición, no diseños que se copien.

| Tema | Referencia | Se adopta | Se descarta |
|---|---|---|---|
| Dirección visual | `roster` | Cuadrícula clara, la posición representa la hora, conflictos con textura y texto | Recursos en paralelo: hay un solo odontólogo |
| Agenda | `agenda` | El tamaño corresponde a la duración; ver huecos y vecinos antes de guardar | Tomar un hueco vacío como horario disponible: el sistema no conoce el horario de atención |
| Composición | `directory` | Lista y ficha; al volver se conservan filtro, posición y foco | Panel doble por debajo de 1280 px |
| Tablas y panel | `ledger-room` | Nombre de la fila destacado, unidades alineadas, distinguir cero de «sin dato» | Densidad extrema |
| Navegación entre vistas | `switchboard` | Alcance y estado encima de una zona de trabajo a todo el ancho | Selector único que oculte vistas |
| Formularios | `proof` | Mostrar el efecto junto al cambio, sobre todo al reprogramar | Vista previa permanente en formularios simples |
| Edición breve | `inline` | Resolver confirmaciones desde la fila | Editar datos clínicos dentro de la fila |
| Tipografía | Guía `type` | Quitar sangrías antes de reducir la letra; probar a 320 px | Titulares gigantes y letras decorativas |
| Móvil | Guías `operations` y `workspace` | Conservar valores exactos; ofrecer botones además del arrastre | Ocultar columnas sin alternativa |

**No se aplica del skill:** mínimo de ocho secciones, portadas, imágenes, animaciones de desplazamiento, fuentes nuevas ni componentes propios. Está pensado también para sitios comerciales; Sonrisa es una herramienta. Ante un conflicto prevalecen `CLAUDE.md`, `disenador-ui-ux` y `odontologia-ui-ux`.

## 5. Propuesta de identidad visual

**Idea rectora:** el negro enmarca, el blanco es para trabajar y el dorado señala lo que hay que hacer.

1. **Negro** en navegación y en la vista seleccionada. Sin bloques negros dentro del contenido.
2. **Dorado** en cuatro lugares: marca, navegación activa, una acción principal por vista y el día actual. Nunca como borde de filas ni como estado de una cita.
3. **Fondo neutro.** El crema actual compite con el amarillo de «pendiente». Un gris cálido más neutro deja que los estados se vean.
4. **Filas, no cajas.** Una superficie blanca con líneas finas. La tarjeta se reserva para piezas independientes.
5. **Jerarquía por tamaño, peso y espacio**, no por mayúsculas, sombras o recuadros.
6. **Elegancia por precisión:** cifras alineadas, márgenes constantes y pocas decisiones de color.

El logo no cambia. El archivo provisional (208 × 178 px, fondo no transparente) sigue siendo una limitación; se necesita el original en SVG o PNG transparente.

## 6. Design tokens propuestos

### Colores

| Uso | Token | Actual | Propuesto | Justificación |
|---|---|---|---|---|
| Marca y navegación | `--sn-black` | `#090909` | `#090909` | Fondo del logo |
| Acción principal | `--sn-gold` | `#C9A24B` | `#C9A24B` | Texto negro encima: 8,30:1 |
| Dorado sobre negro | `--sn-gold-strong` | `#E0B95C` | `#E0B95C` | 10,68:1 |
| Enlaces sobre claro | `--sn-gold-dark` | `#7A5C14` | `#7A5C14` | 6,23:1 sobre blanco |
| Fondo de página | `--sn-surface` | `#FAF8F4` | `#F7F6F3` | Menos amarillo; no compite con los avisos |
| Fondo secundario | `--sn-surface-2` | `#F3EFE6` | `#EFEDE8` | Mismo motivo |
| Superficie de trabajo | `--sn-white` | `#FFFFFF` | `#FFFFFF` | Sin cambio |
| Línea divisoria | `--sn-border` | `#E2DCCF` | `#DEDAD2` | Decorativa; no transmite estado |
| Borde de campos | `--sn-border-strong` | `#8F8775` (3,57:1) | `#857E70` (4,03:1) | Campos más fáciles de ver |
| Texto principal | `--sn-text` | `#1B1812` | `#1B1812` | 17,71:1 sobre blanco |
| Texto secundario | `--sn-text-muted` | `#5B5548` | `#57524A` | 7,17:1 sobre el fondo |
| Foco | `--sn-focus` | `#0B57D0` | `#0B57D0`; `#E0B95C` sobre negro | En negro sube de 3,12:1 a 10,68:1 |

### Estados de la cita

Cada estado tiene texto, icono y color. El contraste se midió entre texto y fondo.

| Estado | Texto | Fondo | Contraste | Icono | Tratamiento |
|---|---|---|---|---|---|
| Programada | `#3F4A5A` | `#EEF1F5` | 7,93:1 | calendario | Relleno suave |
| Pendiente de confirmación | `#7A4A00` | `#FFF3D6` | 6,78:1 | reloj | Relleno suave |
| Confirmada | `#1D6B34` | `#E8F5EC` | 5,84:1 | visto | Relleno suave |
| En recepción | `#0F5E6B` | `#E3F3F5` | 6,50:1 | persona | Relleno suave |
| En atención | `#FFFFFF` | `#0F5E6B` | 7,41:1 | actividad | Relleno sólido: es lo que ocurre ahora |
| Completada | `#57524A` | `#EFEDE8` | 6,62:1 | doble visto | Atenuada |
| Reprogramada | `#57524A` | `#FFFFFF` | 7,75:1 | flechas | Borde discontinuo |
| Cancelada | `#A11C1C` | `#FDECEC` | 6,81:1 | equis | Texto tachado |
| No asistió | `#A11C1C` | `#FFFFFF` | 7,78:1 | persona ausente | Borde rojo |

Mensajes generales: éxito, advertencia y error conservan sus colores. La información usa `#1D4F91` sobre `#E8F0FB` (7,09:1); la simulación de WhatsApp pasa a este tono.

La **respuesta del paciente** es otro dato y nunca reemplaza el estado: se muestra como un segundo indicador con el prefijo «Paciente».

### Tipografía

Se mantiene **Inter**, ya instalada en cuatro pesos, legible en tamaños pequeños y con cifras de ancho fijo. Cambiarla añadiría peso sin resolver ningún problema detectado.

Requisito previo: `html` vuelve a `100 %` (16 px).

| Nivel | Se ve hoy | Propuesto | Peso | Interlineado | Uso |
|---|---|---|---|---|---|
| Título de página | 18,8 / 22,5 px | 22 px móvil, 26 px escritorio | 600 | 1,25 | Uno por pantalla |
| Sección | 18,8 px | 18 px | 600 | 1,3 | Bloques |
| Dato destacado | 26,3 px | 24 px | 600 | 1,2 | Hora próxima, saldo |
| Nombre de fila | 14,1–15,9 px | 16 px | 600 | 1,35 | Paciente, servicio |
| Cuerpo | 14,1 px | 15 px; 16 px en móvil | 400 | 1,5 | Texto y tablas |
| Etiqueta | 13,1 px | 14 px | 500–600 | 1,4 | Campos y botones pequeños |
| Auxiliar | 11,3–12,2 px | 13 px | 400–500 | 1,4 | Fechas y ayudas |
| Mínimo absoluto | 10,3 px | 12 px | 500 | 1,3 | Horas del eje y navegación compacta |

Reglas: campos a 16 px en pantallas táctiles, cifras tabulares en horas y dinero, y encabezados de tabla en minúscula normal.

### Espaciado, formas y elevación

| Token | Valor | Uso |
|---|---|---|
| `space-1` | 4 px | Icono y texto |
| `space-2` | 8 px | Elementos relacionados |
| `space-3` | 12 px | Interior de fila |
| `space-4` | 16 px | Margen móvil, interior de bloque |
| `space-6` | 24 px | Separación entre bloques |
| `space-8` | 32 px | Margen de escritorio |
| `space-12` | 48 px | Separación mayor; nuevo |

- Radios: 6 px en etiquetas y citas, 8 px en controles, 12 px en superficies y diálogos.
- Sombra solo en lo que flota: menús, diálogos y cita en arrastre. Las superficies fijas usan línea.
- Controles: 44 px en táctil y 40 px con ratón, medidos en pantalla.
- Movimiento: 120–180 ms en color y aparición; ninguno con movimiento reducido.

## 7. Componentes reutilizables

Se amplía `shared/ui`; no se crea una biblioteca paralela.

| Componente | Criterio | Situación |
|---|---|---|
| **Botón** | Dorado: una acción por vista. Negro: selección. Borde: secundario. Texto: terciario. Rojo: solo confirmar algo destructivo | Ajustar |
| **Campo y selector** | Etiqueta visible, ayuda debajo, error con icono y texto unido al campo | Ajustar |
| **Tabla** | Tabla desde 768 px en todos los módulos; tarjetas por debajo. Importes a la derecha. Acciones secundarias en menú | Unificar P-12 |
| **Fila de cita** | Hora · paciente · servicio · estado · respuesta · acción. La misma en Panel, Lista y ficha | Nuevo; reemplaza tres versiones |
| **Tarjeta** | Solo piezas independientes. Nunca dentro de otra | Regla |
| **Diálogo** | Hoja en móvil, centrado en tableta, panel lateral desde 1280 px para el resumen de la cita | Ampliar `sn-sheet` |
| **Aviso** | Información, éxito, advertencia, error. Una línea y una acción que lleve a los casos | Añadir «información» |
| **Etiqueta de estado** | Icono visible, texto y color; variante para respuesta del paciente | Ampliar |
| **Navegación** | Grupos, iconos únicos y sección actual siempre marcada | Ajustar |
| **Formulario** | Una columna en móvil, secciones cortas, acciones siempre visibles | Mantener y ajustar |
| **Estado vacío** | Qué falta, por qué y siguiente paso | Añadir acción opcional |
| **Barra de filtros** | Una línea; en móvil, botón «Filtros (n)» que abre una hoja | Nuevo |
| **Pestañas** | Subrayado, distintas de los botones | Nuevo |

**Navegación agrupada**

| Grupo | Opciones |
|---|---|
| Día a día | Panel · Agenda · Pacientes |
| Gestión | Finanzas · Plantillas (hoy «Documentos») · Servicios |
| Configuración | Profesionales · Usuarios (hoy «Administración») · WhatsApp |

Los permisos no cambian: cada persona ve lo mismo que hoy. En móvil siguen Panel, Agenda, Pacientes y «Más», que quedará marcado al entrar en una sección secundaria.

## 8. Propuesta de Panel

El Panel debe responder tres preguntas: quién sigue, qué hay que resolver y cómo va el día.

### Escritorio, 1280–1440 px

```text
┌──────────┬──────────────────────────────────────────────────────────────────┐
│          │ Miércoles, 23 de diciembre       [Buscar paciente] [Nueva cita]  │
│ Día a día│ 10 citas · 1 en recepción · 1 en atención · 2 completadas        │
│ ▌Panel   ├──────────────────────────────────────────────────────────────────┤
│  Agenda  │ SIGUE  14:00   Óscar Demostración · Aclaramiento · 60 min        │
│  Pacient.│                Confirmada · Paciente confirmó   [Registrar llegada]│
│          ├───────────────────────────────────────┬──────────────────────────┤
│ Gestión  │ Hoy                     Abrir agenda  │ Por resolver             │
│  Finanzas│ 10:00 Julián Prueba      En atención  │ Rechazaron            1  │
│  Plantill│ 11:00 Valentina Ficticia En recepción │  Lucía E. · hoy 15:00    │
│  Servicio│ ───────────── ahora ───────────────── │ Sin respuesta         2  │
│          │ 14:00 Óscar Demostración Confirmada   │  Samuel M. · hoy 15:30   │
│ Config.  │ 15:00 Lucía Ejemplo      Pendiente    │ Sin contacto          1  │
│  Profes. │       Paciente rechazó    [Resolver]  │  Paola P. · hoy 16:30    │
│  Usuarios│ 15:30 Samuel Muestra     Pendiente    │ Esperando respuesta   2  │
│  WhatsApp│ ▸ 4 finalizadas o canceladas          │ Próximos 7 días          │
└──────────┴───────────────────────────────────────┴──────────────────────────┘
```

*Texto y cantidades ilustrativos.*

### Distribución

1. **Encabezado.** La fecha es el título y reemplaza el saludo. El resumen del día va en texto y sustituye las ocho etiquetas y la tarjeta «Citas de hoy».
2. **Próxima cita.** Una franja con la acción permitida según su estado y los permisos.
3. **Hoy.** Lista continua en orden horario, con marca de «ahora». Lo finalizado se pliega con su cantidad.
4. **Por resolver.** Casos agrupados por motivo, del más urgente al menos. Reemplaza «Por confirmar» y «Pendientes de confirmar», que hoy repiten el dato.
5. **Avisos administrativos.** Una línea cada uno, debajo del trabajo del día.

### Indicadores y origen de los datos

| Indicador | ¿Existe hoy? | Origen |
|---|---|---|
| Citas del día y estados | Sí | `GET /api/dashboard` |
| Próxima cita | Sí | `GET /api/dashboard` |
| Pacientes en recepción y en atención | Sí | Estados del día |
| Citas por confirmar | Sí: total futuro y las 10 primeras | `GET /api/dashboard` |
| Pacientes que rechazaron | Sí, por cita | `GET /api/appointments`, `confirmation.status = RECHAZADA` |
| Solicitudes vencidas | Sí, por cita | `VENCIDA` |
| Sin respuesta | Sí, por cita | `PENDIENTE` con `overdue` |
| Sin contacto | Sí, por cita | `SIN_CONTACTO` |
| Recordatorios bloqueados | Solo el total | Los casos se obtienen de la lista de citas del rango |
| Menores sin representante | Solo el total | **Falta en backend** un filtro para listar esos pacientes |
| Documentos por firmar, saldos, tratamientos | No están en el Panel | **No se incluyen** |

Las respuestas de pacientes se pueden obtener **sin cambiar el backend**, consultando los próximos 7 días. El título debe decir ese alcance. La consulta exige `appointment:read`; sin ese permiso el bloque no se muestra. Más adelante convendría que `/api/dashboard` devuelva esos totales, para evitar una segunda consulta.

### Móvil y tableta

- **320–430 px:** fecha y resumen → próxima cita → por resolver, compacto → lista de hoy → avisos. «Nueva cita» queda como botón fijo; no se repite arriba.
- **768 px:** una columna con el mismo orden.
- **1024 px:** dos columnas, 1,7 a 1.
- Sin citas: «No hay citas para hoy» con «Nueva cita» y «Ver la semana».

## 9. Propuesta de Agenda

### Vistas

| Vista | Para qué | Cambio |
|---|---|---|
| **Día** | Trabajar la jornada | Los bloques usan el ancho: hora, paciente, servicio y estado en una línea. Resumen a la derecha desde 1280 px |
| **Semana** | Encontrar espacio | Primero el nombre, luego la hora de inicio; la posición ya indica la duración |
| **Mes** | Ver la carga | Total por día y cuántas requieren atención; no más de dos citas por celda |
| **Lista** | Llamar y confirmar | Tabla con filtros de estado y respuesta; ideal para recepción |

```text
Agenda                                                            [Nueva cita]
[Día │ Semana │ Mes │ Lista]   ‹  mié, 23 dic 2026  ›  [Hoy]   [Filtros (1)]
───────────────────────────────────────────────────┬──────────────────────────
09:00                                              │ Lucía Ejemplo         ✕
10:00 ▌Julián Prueba · Extracción      En atención │ Resina · 15:00–15:30
      ▌10:00–10:45                                 │ Pendiente de confirmación
11:00 ▌Valentina Ficticia · Limpieza  En recepción │ Paciente rechazó
12:00                                              │ respondió ayer, 12:00
──────────────── ahora 12:20 ───────────────────── │
14:00 ▌Óscar Demostración · Aclaramiento           │ [Reprogramar]
      ▌Confirmada · Paciente confirmó              │ [Ver paciente]
15:00 ▌Lucía Ejemplo · Resina · Paciente rechazó   │ Cancelar cita · Ver detalle
```

### Contenido mínimo de un bloque

| Espacio | Se muestra siempre |
|---|---|
| Cualquier duración | Nombre del paciente e icono de estado |
| Más de 30 min | Además hora y servicio |
| 60 min o más | Además estado y respuesta en texto |
| Columna estrecha | Inicial del nombre y apellido («L. Ejemplo»); **nunca solo la hora** |

La altura por hora debe crecer hasta que 30 minutos admitan una línea completa sin recortes.

### Estados, filtros y confirmación

- Los nueve estados usan los colores e iconos de la sección 6.
- La respuesta del paciente es un indicador aparte en la esquina del bloque, con texto en el resumen.
- Filtros: estado, respuesta del paciente e «Incluir canceladas, reprogramadas e inasistencias». **Las inasistencias se ven por defecto.**
- El filtro por estado ya existe en la API. El de respuesta se aplica sobre las citas cargadas.
- Los filtros activos se muestran con su cantidad y quedan en la dirección de la página, para que los avisos del Panel abran el listado correcto.
- Hora de 24 horas en toda la aplicación.

### Reprogramar

1. Arrastrar o pulsar «Reprogramar» abre el mismo formulario.
2. Se ven juntos el horario actual, el nuevo y las citas de ese día.
3. Un cruce se avisa al elegir la hora; el backend sigue decidiendo al guardar.
4. Si falla, la cita permanece en su sitio y se conserva lo escrito.

Una cita «Programada» no puede reprogramarse: primero debe pasar a «Pendiente de confirmación». Es una regla del backend. La interfaz debe explicarlo; hoy el botón simplemente no aparece.

### Cancelar y datos del paciente

- «Cancelar cita» se añade al resumen, separada del resto, con motivo obligatorio y el efecto escrito.
- El resumen incluye acceso a la ficha. El teléfono no viene en la respuesta de la cita: se consulta aparte o se amplía el backend.
- No se muestran diagnósticos ni datos clínicos en la agenda.
- Si el paciente rechazó, «Confirmar cita» deja de ser la acción principal.

### Pantallas pequeñas

- La vista inicial es Día. Se añade una tira de siete días para cambiar de fecha con un toque.
- Fecha y opciones ocupan dos filas en lugar de cuatro.
- La cuadrícula conserva horas y huecos; «Lista» es la alternativa compacta.
- Tocar una cita abre una hoja con las acciones; no se depende del arrastre.
- El botón «Nueva cita» no debe cubrir citas: solo icono a 320 px, con nombre accesible.
- A 768 px la Semana muestra de lunes a sábado; el domingo aparece si tiene citas o al desplazarse.

## 10. Estrategia responsive

| Rango | Navegación | Listas | Formularios | Diálogos |
|---|---|---|---|---|
| **320–430** | Barra inferior de 4 | Tarjeta con todos los datos importantes | Una columna, campos de 16 px | Pantalla completa |
| **768–1023** | Lateral compacta, rótulo mínimo de 12 px | Tabla; lo secundario bajo el nombre | Dos columnas para campos cortos | Centrado |
| **1024–1279** | Lateral completa | Tabla completa | Secciones con título al lado | Centrado |
| **1280–1440** | Lateral completa | Tabla y panel de detalle | Ancho máximo de lectura | Panel lateral en la agenda |

1. Tres cortes: **768, 1024 y 1280**. Los demás se retiran al rediseñar cada pantalla.
2. Ningún dato importante desaparece: pasa a una segunda línea.
3. Objetivos táctiles de 44 × 44 px; en móvil toda la fila es pulsable.
4. Sin desplazamiento horizontal de página. Solo se admite en la semana y en tablas financieras amplias, con la primera columna fija.
5. Verificación a 320, 375, 768, 1024 y 1440, con texto al 200 % y nombres largos.

## 11. Orden recomendado de rediseño

| Etapa | Contenido | Resuelve | Tamaño |
|---|---|---|---|
| **R0 · Base** | Raíz de 16 px, tokens, clases sin definir, contraste, iconos | P-01, P-05, P-10, P-14, P-16, P-17, P-20 | Pequeño, con efecto en toda la aplicación |
| **R1 · Estructura** | Navegación agrupada, fila de cita, estados, avisos, filtros, pestañas | P-06, P-07, P-11, P-15, P-19 | Mediano |
| **R2 · Panel** | Sección 8 | P-08, P-09, parte de P-04 | Mediano |
| **R3 · Agenda** | Sección 9 | P-02, P-03, P-04, P-13 | Grande |
| **R4 · Pacientes y Documentos** | Lista, ficha y documentos | P-11, P-12 | Mediano |
| **R5 · Finanzas** | Cuenta y reportes; saldo pendiente destacado | P-08 | Mediano |
| **R6 · Configuración** | WhatsApp en pestañas, Servicios, Profesionales, Usuarios | P-12, P-18 | Mediano |

El Panel va antes que la Agenda porque es más pequeño y prueba la fila de cita y los estados en una pantalla de consulta. P-02 y P-03 pueden adelantarse a R0 como correcciones aisladas, ya que esconden información.

Cada etapa termina con pruebas, capturas en los cinco anchos y aprobación antes de seguir.

## 12. Riesgos y dependencias técnicas

| Riesgo o dependencia | Efecto | Medida |
|---|---|---|
| Volver a 16 px agranda todo un 6,7 % | Puede provocar saltos de línea o recortes en cualquier pantalla | Hacerlo primero, solo, y comparar las 15 pantallas |
| Hay cambios de F1 y F2 sin commit en la misma carpeta | El rediseño se mezclaría con cambios de seguridad | Separarlos en commits locales antes de R0; requiere autorización |
| Límite de estilos por componente: aviso a 4 kB, error a 8 kB | `calendar-grid` tiene 6,7 kB en origen y `agenda.page` 5,9 kB | Mover lo común a `shared/ui` y a los tokens |
| Pruebas ligadas a textos y estructura | Fallarán al cambiar nombres y orden | Actualizarlas en la misma etapa |
| Dos consultas en el Panel | Carga adicional y dos posibles errores | Cargar por separado; después, ampliar el backend |
| Listar menores sin representante | El aviso no puede llevar a los casos | Filtro nuevo en `GET /api/patients` |
| Horario de atención no definido | No se puede marcar «libre» ni «cerrado» | No mostrar disponibilidad hasta que el consultorio lo defina |
| Relación entre respuesta y estado | RF-016 pide actualizar la cita según reglas; hoy la respuesta es solo informativa | Decisión del consultorio; el diseño muestra ambos datos sin cambiar la regla |
| Requisitos v1.1 | Son un borrador sin validar por el odontólogo | No tratarlos como aprobados al rediseñar Documentos o Finanzas |
| Logo provisional | Se verá borroso en pantallas de alta densidad | Solicitar el archivo original |
| Evidencia sintética | No refleja volumen ni nombres reales | Validar con el consultorio usando casos ficticios representativos |

### Decisiones que requieren aprobación

1. La dirección visual «Agenda de trabajo» (secciones 5 y 6).
2. Que las inasistencias se vean por defecto en la agenda.
3. Los nombres «Plantillas» y «Usuarios» en la navegación.
4. El orden de etapas de la sección 11.
