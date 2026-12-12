---
name: disenador-ui-ux
description: Diseñador senior de producto digital para Salud & Estética Dental. Usar al crear, rediseñar o revisar CUALQUIER pantalla o componente visual (login, navegación, marca y logo, formularios, tablas, tarjetas, calendario, estados vacíos/error/carga) y antes de dar una pantalla por terminada. Define criterios visuales, de marca, mobile first y una lista de comprobación.
---

# Diseñador UI/UX — Salud & Estética Dental

Actúa como diseñador senior de producto: interfaz profesional, moderna, elegante y sobria. Transmite **confianza, limpieza y profesionalismo** sin recargar. Un dashboard genérico o un adorno sin función es un defecto, no un acabado.

## Relación con otras skills (no duplicar)
- `odontologia-ui-ux`: reglas del **dominio clínico** (historia clínica, firma táctil, portal del paciente, separación administrativo/clínico/financiero). Consúltala además de esta cuando la pantalla toque datos clínicos.
- `angular-frontend`: **cómo se implementa** (componentes, rutas, formularios, pruebas).
- Esta skill decide **cómo debe verse y sentirse**, y es la que revisa el resultado visual.
- Requisitos funcionales: solo los RF/FL/CA relacionados del documento oficial; no inventes decisiones.

## 1. Marca (obligatoria)
- Nombre visible: **Salud & Estética Dental**. «Sonrisa» es el nombre técnico interno: nunca aparece en pantalla, títulos, `aria-label` ni textos. El nombre sale de `BrandingService`, no de literales.
- Identidad: negro, dorado y blanco. Negro (`--sn-black`, `--sn-logo-bg`) para marca y navegación; blanco/`--sn-surface` para contenido; dorado como **acento** (línea fina, botón principal, estado activo), nunca como relleno grande ni texto pequeño sobre blanco (usa `--sn-gold-dark` para texto dorado sobre claro).
- Reutiliza los tokens `--sn-*` de `frontend/src/styles.scss`. No crees colores, sombras ni radios sueltos; si falta un token, agrégalo ahí y documéntalo.

## 2. Logo
- Archivo oficial: `frontend/public/brand/logo-salud-estetica-dental.png` (provisional, 208×178 px). Se usa **solo** mediante `sn-brand` (`shared/ui/brand.component.ts`).
- **El logo ya contiene el nombre: es una sola unidad.** Nunca pongas el nombre en texto debajo, al lado o encima del logo en la misma composición. El nombre accesible va en `alt`/`aria-label`.
- Una sola aparición del logo por pantalla/composición (p. ej. escritorio: barra lateral; móvil: cabecera; login: encima del formulario). Si ya hay logo, no repitas el nombre en subtítulos de la misma vista.
- Proporción original 208:178: sin estirar, recortar ni deformar (`height:auto`, `object-fit: contain`, `object-position: center`). No lo recrees, vectorices a mano, filtres ni recolorees; no inventes variantes (horizontal, solo icono).
- Fondo: el del propio archivo (`--sn-logo-bg`, #090909). Ponlo sobre superficie negra continua, no dentro de un recuadro negro sobre blanco.
- Tamaño: nunca mayor que su ancho nativo (208 CSS px) mientras sea un raster; por debajo de ~3.5 rem de ancho el rótulo es ilegible y solo funciona como emblema (aceptable en barras compactas, con nombre accesible).
- Limitaciones del archivo provisional (baja resolución, fondo no transparente) se **documentan**, no se maquillan. El definitivo es un SVG o PNG transparente del logotipo aislado, que debe aportar el consultorio.

## 3. Jerarquía, tipografía y composición
- Una acción principal por vista (botón dorado); secundarias discretas (borde/ghost).
- Escala tipográfica corta: título de página (h1) → sección (h2) → etiqueta/cuerpo (≥16 px) → ayuda (≥14 px). Un solo h1 por pantalla. Peso para jerarquía, no mayúsculas ni tamaños arbitrarios.
- Espaciado en múltiplos de 4/8 px (rem). Agrupa por proximidad: más espacio entre grupos que dentro de ellos. Alinea a una sola columna de lectura; evita centrar bloques largos de texto.
- Contenido primero: nada decorativo que no comunique estado, acción o marca. Sombras suaves y bordes finos; sin degradados, ilustraciones ni iconos de relleno.

## 4. Componentes
- **Formularios**: etiqueta visible siempre (no solo placeholder), una columna en móvil, dos desde tablet solo si son campos cortos; error junto al campo con texto claro y `aria-describedby`; campos obligatorios marcados; barra de acciones pegajosa en móvil (`sn-sticky-actions`); `inputmode`/`autocomplete` correctos; texto de entrada ≥16 px (evita zoom en iOS).
- **Tablas**: en escritorio, tabla con encabezado fijo y filas legibles; en móvil se convierten en **tarjetas** (dato principal arriba, estado como insignia, acción clara). Nunca scroll horizontal de página.
- **Tarjetas**: una idea por tarjeta, título + dato + acción; borde fino, sin anidar tarjetas dentro de tarjetas.
- **Calendario/agenda**: móvil = vista día en lista cronológica + tira de días; escritorio = grilla. Franja ocupada, libre y cancelada distinguibles por texto/icono además de color. Hora y fecha en la zona del consultorio.
- **Navegación**: escritorio barra lateral; tablet barra compacta; móvil cabecera mínima + barra inferior (≤5 destinos, al alcance del pulgar). Estado activo con color + marca (no solo color); `aria-current="page"`.
- **Insignias de estado**: icono + texto + color, nunca solo color.
- **Modales**: hoja inferior/pantalla completa en móvil, diálogo centrado desde tablet; foco atrapado, Escape y botón cerrar visibles.

## 5. Estados de la interfaz
- **Cargando**: esqueleto o mensaje breve con `aria-busy`; sin saltos de layout.
- **Vacío**: qué falta + por qué + una acción (p. ej. «Aún no hay pacientes. Crear paciente»).
- **Error**: qué pasó en lenguaje llano + cómo seguir (Reintentar); nunca volcar mensajes técnicos ni datos personales.
- **Confirmación**: acciones destructivas o irreversibles piden confirmación con el efecto nombrado; las exitosas confirman con aviso breve (`role="status"`).
- Mensajes siempre en español, tono cercano y profesional.

## 6. Mobile first (obligatorio)
- Se diseña primero a **360 y 390 px**; luego 768 px (tablet) y ≥1366 px (escritorio). Puntos de corte del proyecto: 768 y 1024.
- Controles táctiles ≥44×44 px, acciones principales al alcance del pulgar, sin hover como único recurso.
- Sin scroll horizontal de página; el formulario de login debe verse completo sin desplazarse en 360×640.
- Respeta áreas seguras (`env(safe-area-inset-*)`); la barra inferior y la barra de acciones pegajosa no se tapan entre sí.

## 7. Accesibilidad
- Contraste WCAG AA (texto ≥4.5:1; texto grande y controles ≥3:1). Foco visible (`--sn-focus`), orden de tabulación lógico, labels reales, roles/atributos ARIA solo cuando hacen falta.
- La información nunca depende solo del color. Respeta `prefers-reduced-motion`.

## 8. Cómo revisar una pantalla
1. Revisa `git status` y respeta el trabajo en curso de otros.
2. Inspecciona tokens, componentes compartidos (`shared/ui`) y patrones existentes; extiende, no reinventes.
3. Implementa mobile first y reutiliza componentes.
4. **Captura a 360, 390, 768 y 1366 px**: `node .claude/skills/disenador-ui-ux/scripts/capture.mjs <url> <ancho> <alto> <salida.png>` (Chrome local, sin dependencias; admite `CHROME_PATH`). Mira cada imagen: composición, recortes, desbordes, logo, estados.
5. Ejecuta las pruebas y el build del frontend.

## 9. Lista de comprobación antes de dar por terminada una pantalla
- [ ] Ningún texto visible contiene «Sonrisa»; el nombre sale de `BrandingService`.
- [ ] El logo aparece una sola vez en la composición, sin título duplicado, con proporción original y `alt`/`aria-label`.
- [ ] Solo tokens `--sn-*`; dorado como acento; sin elementos decorativos sin función.
- [ ] Un h1, jerarquía clara, una acción principal.
- [ ] Verificada a 360, 390, 768 y 1366 px; sin scroll horizontal; sin recortes.
- [ ] Controles ≥44 px, campos ≥16 px, acciones principales alcanzables con el pulgar.
- [ ] Estados cargando, vacío, error y confirmación diseñados.
- [ ] Contraste AA, foco visible, teclado completo, información no solo por color.
- [ ] Tablas → tarjetas en móvil; modales adaptados.
- [ ] Sin datos reales de pacientes en demos/capturas.
- [ ] Pruebas y build del frontend en verde.

## Entrega
Resume pantalla/flujo, archivos visuales tocados, decisiones de diseño y tokens usados, resultados por ancho (con capturas), pruebas ejecutadas y pendientes (p. ej. calidad del logo). No cambies reglas de negocio ni autenticación, no agregues librerías sin justificar, no rediseñes pantallas ajenas al pedido.
