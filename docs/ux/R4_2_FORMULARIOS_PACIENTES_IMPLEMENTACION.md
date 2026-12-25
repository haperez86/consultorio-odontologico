# R4.2 — Formularios de creación y edición de pacientes

**Estado:** implementado en local el 2026-12-23, pendiente de aprobación. Sin commits ni despliegue. R4.3 (ficha) no se ha iniciado.
**Referencias:** RF de pacientes y duplicados de la especificación v1.0; diagnóstico y maquetas R4 en `docs/ux/`.

## 1. Resumen de R4.2

- «Nuevo paciente» y «Editar paciente» comparten una misma pantalla rediseñada, con dos grupos: Identificación y Contacto.
- Al guardar con errores aparece un resumen al inicio, con acceso directo a cada campo.
- El teléfono y el documento se validan con las reglas reales del servidor.
- El posible duplicado se avisa junto a las acciones y exige una acción aparte para continuar.
- Salir con cambios sin guardar pide confirmación. El bloqueo de sesión nunca espera a esa confirmación.
- No cambian campos, obligatoriedad, roles, permisos, contratos, backend ni base de datos.

## 2. Cambios en creación

- Título «Nuevo paciente», propósito en una frase y nota sobre los campos obligatorios y opcionales.
- Botón principal «Crear paciente»; mientras se envía, queda desactivado y dice «Guardando…».
- Un segundo envío se ignora mientras se consultan duplicados o se guarda.
- Si falla el servidor o la conexión, los datos escritos se conservan.
- Si no cargan los tipos de documento, hay un botón «Reintentar» junto al campo.

## 3. Cambios en edición

- Encabezado «Editar paciente» con el nombre guardado debajo. El nombre no cambia mientras se escribe.
- **Diferencia con la maqueta:** la maqueta mostraba también documento y edad. Se omiten porque el encargo pide no exponer documentos completos en el encabezado.
- Botón principal «Guardar cambios».
- Si el servidor responde que el documento ya existe, ahora se puede corregir o justificar. Antes la edición quedaba sin salida, aunque el servidor ya aceptaba la justificación.

## 4. Protección de cambios sin guardar

| Salida | Comportamiento con cambios |
|---|---|
| Cancelar, Atrás, Adelante, menú y otras rutas | Diálogo «¿Salir sin guardar?» |
| «Cerrar sesión» del menú | El mismo diálogo |
| Recargar o cerrar la pestaña | Aviso nativo del navegador; su texto no se puede cambiar |
| Bloqueo por inactividad, sesión vencida o cierre en otra pestaña | **Sin aviso: el bloqueo es inmediato** |

- El diálogo ofrece «Continuar editando» y «Salir y descartar». Escape y el botón de cierre equivalen a continuar.
- Solo hay un aviso a la vez, aunque se insista.
- Se comparan los valores con los iniciales: escribir algo y deshacerlo no cuenta como cambio. Tras guardar tampoco se avisa.
- Al cancelar un «Atrás», el historial queda como estaba y la búsqueda de la lista se conserva. Para eso se activó `canceledNavigationResolution: 'computed'` en la configuración de rutas.

> **El bloqueo de sesión puede hacer perder lo que no se ha guardado.** Es deliberado: la seguridad tiene prioridad. No se guarda ningún borrador, porque contendría datos personales.

## 5. Validaciones de teléfono y documento

Tomadas de `Fields.java`. El servidor sigue siendo la autoridad final.

| Campo | Regla |
|---|---|
| Teléfono y teléfono secundario | Números, espacios, guiones y paréntesis; `+` inicial opcional; de 7 a 30 caracteres sin contar el `+`; empieza y termina en número |
| Número de documento | Hasta 30 caracteres; letras sin tilde, números, espacios, puntos y guiones; empieza con letra o número |
| Dirección | Hasta 250 caracteres (el formulario aceptaba 200) |
| Fecha de nacimiento | No futura según el día de Bogotá; edad máxima de 120 años |

- Se quitan los espacios de los extremos antes de validar y enviar.
- Los errores del servidor, que llegan como `campo: mensaje`, se muestran en su campo. Los que no corresponden a ninguno se muestran como mensaje general.

## 6. Resumen de errores

- Indica cuántos campos hay que revisar y describe cada error.
- Recibe el foco y queda visible bajo la cabecera fija del móvil.
- Cada error es un botón que lleva al campo y lo enfoca. La lista se actualiza al corregir.
- Reúne errores del formulario y del servidor. No muestra un texto genérico si el servidor da detalles por campo.

## 7. Manejo de posibles duplicados

- El aviso aparece junto a las acciones, recibe el foco y dice que el paciente todavía no se ha creado.
- Muestra nombre, motivo de la coincidencia y los tres últimos caracteres del documento. No muestra la fecha de nacimiento.
- El botón principal **no** se convierte en «Crear de todos modos»: desaparece, y esa acción está dentro del aviso, después de la justificación.
- En móvil, la barra ofrece «Revisar aviso», que solo lleva hasta él.
- Se mantienen las reglas del servidor: justificación de 10 a 500 caracteres. Los saltos de línea se envían como espacios porque el servidor no los admite.
- Cambiar un dato de identificación descarta el aviso y obliga a consultar de nuevo.

## 8. Adaptación responsive

- Móvil: una columna, acciones en una sola línea fija sobre el menú y diálogo de salida desde abajo.
- Desde 768 px: dos columnas y acciones al final, a la derecha.
- Medido en 320, 375, 768, 1024 y 1440 px, en 105 capturas: sin desplazamiento horizontal, sin textos cortados, sin contrastes por debajo de 4,5:1 y sin texto menor de 12 px.
- Los controles de menos de 44 px que detectó la medición son enlaces de la ficha, fuera de este alcance.

## 9. Componentes reutilizados

`sn-sheet`, `sn-sticky-actions`, `sn-state`, `errorMessage`, `fullName` y las clases globales de formulario, tarjeta y aviso. Sin tokens ni dependencias nuevas.

## 10. Componentes nuevos o modificados

Rutas relativas a `frontend/src/app/`.

| Archivo | Cambio |
|---|---|
| `core/navigation/unsaved-changes.service.ts` (+ spec) | Nuevo. Servicio y guard de salida reutilizables |
| `shared/ui/unsaved-changes.component.ts` | Nuevo. Diálogo y aviso nativo |
| `features/patients/patient-form.page.scss` | Nuevo |
| `features/patients/patient-form-leave.spec.ts` | Nuevo. Salidas y bloqueo con la aplicación completa |
| `features/patients/patient-form.page.ts`, `.html`, `.spec.ts` | Rediseño y pruebas |
| `features/patients/patients.routes.ts` | Guard de salida en crear y editar; permisos sin cambios |
| `app.config.ts` | Restauración del historial al cancelar una salida |
| `features/shell/layout/shell.component.ts` | «Cerrar sesión» consulta antes si hay cambios |
| `shared/ui/sheet.component.ts` | Opción `compact`, desactivada por defecto |
| `shared/ui/sticky-actions.component.ts` | Opción `inline`, desactivada por defecto |
| `shared/util/http-errors.ts` | `fieldErrors`, errores del servidor por campo |

## 11. Pruebas ejecutadas

- Suite completa del frontend: **760 pruebas correctas en 73 archivos** (antes, 712 en 71).
- Build de producción correcto: 336,58 kB iniciales. Se mantiene el aviso anterior de 46 bytes en `agenda.page.scss`.
- Se ajustó una prueba existente: esperaba el texto genérico «Este campo es obligatorio.» y ahora exige los cinco mensajes específicos.
- Comprobación de eficacia: se rompieron a propósito cuatro protecciones (historial, prioridad del bloqueo, respuesta tardía y aviso tras guardar). La segunda no la detectaba ninguna prueba; se añadió una que sí.
- Chrome real con respuestas simuladas: Atrás, Adelante, menú, Escape, recarga, resumen, duplicado, guardado y bloqueo con cambios.
- No se ejecutaron pruebas de backend: no se modificó.

## 12. Capturas generadas

105 archivos en `docs/ux/capturas-r4-2/`, con el nombre `<estado>-<ancho>.webp` y cinco anchos por estado. Todos los datos son ficticios.

| Estado | Prefijo |
|---|---|
| Creación | `nuevo`, `nuevo-completa` |
| Creación con errores y resumen | `nuevo-errores`, `nuevo-errores-completa` |
| Formato de teléfono y documento | `nuevo-formato`, `nuevo-formato-completa` |
| Rechazo o caída del servidor | `nuevo-rechazo-servidor`, `nuevo-sin-servicio` |
| Duplicado | `duplicado`, `duplicado-completa`, `duplicado-sin-justificar` |
| Edición | `editar`, `editar-completa`, `editar-errores`, `editar-errores-completa`, `editar-documento-repetido` |
| Confirmación de salida | `salir-nuevo`, `salir-editar` |
| Roles | `rol-admin-editar`, `rol-odontologo-editar` (sin acceso), `rol-auxiliar-editar` |

## 13. Limitaciones

- Validado con respuestas simuladas, no contra el servidor ni la base reales.
- No se probó en teléfonos físicos ni con lector de pantalla.
- El servidor rechaza teléfonos que empiezan con paréntesis, como `(601) 555 1234`. El formulario lo explica, pero no puede aceptarlo.
- Si se confirma la salida mientras se está guardando, el servidor puede completar el guardado igualmente.
- Las reglas de formato están repetidas en frontend y backend; si cambian en el servidor hay que actualizarlas aquí.

## 14. Pendientes para R4.3

- Confirmar en la ficha «Paciente creado» o «Cambios guardados»: requiere modificar la ficha.
- Rediseño de la ficha y sus enlaces de menos de 44 px.
