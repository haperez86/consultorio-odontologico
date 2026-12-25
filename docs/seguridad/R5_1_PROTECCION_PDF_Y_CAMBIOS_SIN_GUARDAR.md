# R5.1: protección de PDF clínicos y cambios sin guardar

Fecha: 23 de diciembre de 2026. Alcance: solo frontend, en local. Sin cambios en backend, contratos, permisos ni base de datos. Pendiente de revisión.

**Resultado.** Los PDF de pacientes se ven dentro de la aplicación y desaparecen con el bloqueo de sesión, también en otras pestañas. Salir de una atención o de un borrador con cambios avisa antes de perderlos. El bloqueo nunca espera a ese aviso.

**Validado con respuestas simuladas y datos ficticios.** No se comprobó contra el backend real ni en teléfonos físicos.

## 1. Diagnóstico de apertura de PDF

Los PDF de pacientes se obtienen siempre con una petición autenticada, como `Blob`. No hay enlaces directos del servidor a ellos.

| Punto de apertura | Antes | Ahora |
|---|---|---|
| Historia › Documentos y procedimientos del plan, «Ver PDF» | `window.open` de una URL `blob:` | Visor de la aplicación |
| Borrador, «Ver vista previa (PDF)» | `window.open` de una URL `blob:` | Visor de la aplicación |
| Revisión profesional, PDF incrustado | `iframe` en la página | Igual, con el componente común |
| Revisión profesional, «Abrir PDF» | Enlace `target="_blank"` a la URL `blob:` | «Ampliar PDF», en el visor |
| Descargas (firmado, emitido, copia diligenciada) | Archivo en el equipo | Sin cambios |
| Firma pública (`/firmar`) | `iframe` y enlace en otra pestaña | Sin cambios: no usa sesión y la firma remota está deshabilitada (F1) |
| Archivos de plantillas | Descarga directa | Sin cambios: no son documentos de pacientes |
| Comprobantes de Gastos | `window.open` de una URL `blob:` | Sin cambios: pertenece a Finanzas (sección 14) |

**Causa del problema.** Una pestaña `blob:` no ejecuta la aplicación. No recibe el bloqueo ni nadie puede cerrarla.

## 2. Tipos de visor

| Visor | Quién lo controla | Con el bloqueo |
|---|---|---|
| Hoja de la aplicación con `iframe` | La aplicación controla la hoja y el `iframe`; el navegador, su contenido | Se retira |
| Pestaña `blob:` propia | El navegador | Seguía visible. Ya no se usa con documentos de pacientes |
| Archivo descargado o impreso | El usuario y su equipo | Fuera de alcance |

## 3. Mecanismo aplicado

- `shared/ui/pdf-frame.component.ts` es la única pieza nueva de la aplicación. Muestra el `Blob` y administra su URL temporal.
- Se coloca dentro de `sn-sheet`, que recibió la opción `wide`.
- No escucha la sesión por su cuenta. `App` ya desmonta toda la interfaz al bloquear, y con ella el visor.
- Cubre inactividad, `401`, «Cerrar sesión» y bloqueo desde otra pestaña, sin temporizadores nuevos.
- Una respuesta tardía no muestra nada: el interceptor la cancela con el bloqueo y la pantalla la cancela al cerrarse.
- El archivo se trata siempre como `application/pdf`, aunque el servidor declare otro tipo.
- La auditoría no cambia: ver usa `disposition=inline` y descargar, `attachment`.

## 4. Comportamiento entre pestañas

Se usa la marca de `localStorage` que ya existía (`sn-sesion-cerrada`). Solo contiene el motivo del cierre.

Prueba con dos pestañas reales de Chrome, en los cinco anchos: se cierra la sesión en A con un PDF abierto en B.

| Comprobación en B | Resultado |
|---|---|
| Visor y datos | Retirados; muestra el inicio de sesión |
| URL temporal del PDF | Revocada |
| Atrás y Adelante | Siguen en el inicio de sesión |
| Tiempo con B en segundo plano | Entre 0,4 y 1,5 s |
| Tiempo con la pestaña visible (prueba aparte) | 18 ms |

En segundo plano la pestaña no está a la vista. La demora puede deberse a que el navegador reduce la actividad de esas pestañas; no se investigó más.

## 5. URLs temporales y blobs

- Se crea una URL al abrir y se revoca al cerrar, cambiar de archivo, salir o bloquear.
- Las pantallas sueltan sus referencias al `Blob` al destruirse. La memoria la libera el navegador cuando lo decide.
- La URL de una descarga se revoca a los 10 segundos, como antes.
- No se guarda nada del documento en `localStorage`, `sessionStorage`, `history.state`, `window.name`, cookies ni en la dirección. La aplicación no usa IndexedDB.

## 6. Limitaciones del visor nativo

- **Botones propios.** El visor de Chrome incluye descargar, imprimir y otras acciones. Esa descarga no queda registrada como tal. Ya ocurría antes.
- **Archivo entregado.** Revocar la URL impide volver a abrirla. No recupera lo que alguien ya descargó, imprimió o capturó.
- **Lectura prolongada.** El navegador no informa de la actividad dentro del PDF. Tras 5 minutos de lectura sin tocar el resto de la página, la sesión se bloquea.
- **Teléfonos.** Si el navegador declara que no muestra PDF dentro de la página, se explica y se ofrece descargar. En iPhone y Android falta probarlo con equipos reales.

## 7. Notas de atención

El aviso cubre notas, examen, procedimiento y adenda. Aparece al cambiar de sección, volver a la lista o a la ficha, usar el menú, Atrás, Adelante, «Cerrar sesión» y al cancelar un procedimiento o una adenda. Para abrir otra atención hay que volver antes a la lista, así que también queda cubierto. Al recargar o cerrar la pestaña, el navegador muestra su propio aviso.

- Se comparan los textos con lo último guardado. Abrir la atención o deshacer lo escrito no avisa.
- Tras un error, el texto se conserva, el aviso sigue activo y se puede reintentar.

Se corrigieron tres pérdidas silenciosas encontradas al implementar:

| Caso | Antes | Ahora |
|---|---|---|
| Guardar notas con el examen a medias, o al revés | Se borraba lo no guardado | Se conserva |
| Escribir mientras se guarda | Se perdía | Se conserva como pendiente |
| Cerrar la atención con el examen sin guardar | Se perdía | El botón se deshabilita y explica por qué |

Si las notas cambiaron en otra parte, se envía la versión con la que se leyeron. Así el control de versión del backend puede rechazarlas y no se sobrescriben sin aviso.

## 8. Borradores de documentos

- El aviso cubre los campos del borrador y las selecciones clínicas marcadas sin confirmar.
- Volver a un valor original deja de contar como cambio.
- Lo escrito mientras se guarda se conserva.
- «Emitir» y «Vista previa» guardan primero. Si el usuario sale durante ese guardado, la acción siguiente ya no se envía.

No cambian la generación, la firma, la autorización ni las plantillas.

## 9. Reutilización del servicio de cambios sin guardar

Se usa `UnsavedChanges` de R4.2, con su mismo diálogo y su misma guarda de ruta.

| Ampliación | Motivo |
|---|---|
| `whenCanLeave()` | Las secciones de la historia no son rutas |
| Entrada `saving` en el diálogo | No ofrecer «descartar» lo que ya se envió |

Los formularios de pacientes no usan estas ampliaciones y sus pruebas pasan sin cambios.

## 10. Prioridad del bloqueo

Al bloquear, la interfaz se retira de inmediato aunque el aviso esté abierto. **Los cambios sin guardar se pierden.** No se guardan copias en el navegador, por decisión de seguridad.

## 11. Guardados en curso

- El botón muestra «Guardando…» y no permite un segundo envío.
- Al intentar salir, el diálogo dice «Guardado en curso», con «Esperar aquí» y «Salir sin esperar».
- Si termina bien con el diálogo abierto, la salida continúa sola. Si falla, el diálogo pasa a hablar de cambios sin guardar.
- La aplicación no cancela ni repite escrituras al salir de la pantalla.
- **Posible diferencia.** Si se sale, o si la sesión se bloquea durante un guardado, el servidor puede haberlo completado sin que la pantalla lo muestre. Hay que volver a abrir el registro para comprobarlo.

## 12. Pruebas

| Comprobación | Resultado |
|---|---|
| Suite completa del frontend | 837 de 837 pruebas, 78 archivos |
| Pruebas nuevas | 48, en 4 archivos |
| Las de pantalla contra el código anterior | 40 de 45 fallan, como se esperaba. Las otras 5 cubren lo que ya funcionaba |
| Compilación completa | Correcta, con el aviso previo de 46 bytes en `agenda.page.scss` |

Dos pruebas anteriores se actualizaron porque comprobaban la apertura en otra pestaña o el `iframe` anterior. Ahora exigen que el PDF se muestre dentro y que no se abra ninguna pestaña.

Al ejecutar la suite en dos mitades simultáneas, 3 pruebas superaron el límite de 5 segundos en la primera carga de una pantalla. En la ejecución normal pasan todas.

En Chrome no hubo desplazamiento horizontal, texto menor de 12 px, contraste insuficiente ni controles pequeños en las 95 capturas medidas. La medición no incluye el interior del visor nativo.

## 13. Capturas

105 imágenes en `docs/ux/capturas-r5-1/`: 21 estados en cinco anchos.

| Ancho del nombre | Resolución |
|---|---|
| 320 | 320 × 568 |
| 375 | 375 × 812 |
| 768 | 768 × 1024 |
| 1024 | 1024 × 768 |
| 1440 | 1440 × 900 |

## 14. Riesgos abiertos

| Riesgo | Detalle |
|---|---|
| Otros formularios clínicos | Anamnesis, alergias, medicamentos, diagnósticos, planes, ortodoncia, odontograma y el motivo de una atención nueva siguen sin aviso |
| Otras ventanas del documento | Nuevo documento, lista de revisión, motivos, firma en persona y control de sesión no avisan de datos a medias |
| Comprobantes de Gastos | Se abren en una pestaña fuera del bloqueo. Necesita autorización por ser de Finanzas |
| Confirmación de guardado | Aparece arriba y en teléfonos puede quedar fuera de la vista |
| Trabajo perdido por bloqueo | Aceptado: la seguridad tiene prioridad |

## 15. Limitaciones que requieren backend o infraestructura

- **Descargas desde el visor nativo.** Para registrarlas o impedirlas haría falta otro visor o entregar los documentos como imágenes por página.
- **Copias locales.** Marcas de agua o control de equipos dependen del servidor o de la administración de los dispositivos.
- **Actividad durante la lectura.** El visor nativo no la informa. Haría falta un visor propio.
- **Resultado incierto de un guardado.** Un identificador de operación en el servidor permitiría comprobar si se completó.

`PROTECCION_GLOBAL_SESION_E_INACTIVIDAD.md` aún menciona como pendiente el PDF en otra pestaña. Para los documentos de pacientes, este informe actualiza ese punto.
