 # R5.2 — Rediseño del módulo Documentos

Estado: aprobado y cerrado en local el 23/12/2026. Solo frontend. R5.3 y R5.4 no se han iniciado.

## 1. Resumen

- La lista de documentos y el detalle nombran siempre al paciente (D-03).
- «Descargar PDF firmado» y «Ver documento» están en el encabezado del detalle (D-04).
- La lista tiene búsqueda, filtros y grupos: por completar, firmados y sin vigencia.
- Las confirmaciones y los errores quedan fijos a la vista en móvil.
- Las plantillas se presentan como filas, con nombre, tipo, estado y fechas.

### Diagnóstico de funcionalidades

| Clasificación | Funcionalidad |
|---|---|
| Implementadas | Lista por paciente, creación de borrador, edición, vista previa, emisión, revisión y aprobación, firma en persona, rechazo, expiración, anulación, revocación de autorizaciones, control por sesión, verificación de integridad, historial, consulta y descarga de PDF, catálogo de plantillas, versiones y reglas por servicio |
| Parciales | Tipo de documento: la lista del servidor no lo incluye y se obtiene del catálogo. Firma remota: existe en código, pero está deshabilitada por decisión de F1 |
| No encontradas | Lista general de documentos de todos los pacientes (el servicio exige un paciente), búsqueda o filtros en el servidor, botón propio de impresión, carga de archivos del paciente (RF-030) |
| No verificables | Comportamiento con el backend y los datos reales, y lectura en teléfonos físicos: solo se usaron respuestas simuladas |

## 2. Lista

Una superficie con filas continuas en todos los anchos. Cada fila muestra nombre, tipo, versión, fecha relevante y estado con texto, icono y color. En los documentos abiertos indica qué firma obligatoria falta. Toda la fila abre el documento. Los grupos ordenan los diez estados existentes; no crean estados nuevos.

## 3. Búsqueda y filtros

- Búsqueda por nombre del documento, sin distinguir tildes ni mayúsculas.
- Filtros por estado y tipo, solo con los valores presentes.
- Actúan sobre la lista que el servidor ya entrega completa. No se agregaron parámetros al servicio.
- Se muestran el recuento, los filtros aplicados y «Quitar filtros».
- Nada se guarda en la dirección ni en el navegador.

## 4. Detalle

El encabezado reúne documento, paciente, estado, tipo, fecha, versión y acciones. El orden depende del estado:

| Estado | Primero |
|---|---|
| Borrador | Formulario |
| Pendiente de revisión | Revisión profesional |
| Aprobado para firma | Participantes y firmas |
| Firmado o cerrado | Firmas y autorizaciones |

Revisión ya aprobada, control por sesión, archivos e integridad, fechas e historial quedan plegados en «Respaldo». Expirar y anular están al final, separados. Después de una acción, la pantalla se actualiza sin vaciarse ni perder la posición.

## 5. Identificación del paciente

Se muestran nombre, final del documento de identidad y edad. No se muestran el número completo ni el teléfono. En el detalle manda el paciente registrado en el documento, no el de la dirección. Al cambiar de paciente o de documento se retira lo anterior y se descartan las respuestas tardías.

La excepción es la firma en persona: esa ventana conserva el número completo porque quien atiende debe verificar la identidad.

## 6. PDF protegido

«Ver documento» usa `sn-pdf-frame` y la ventana común de R5.1. No hay otro visor, `window.open` ni `target="_blank"`. El bloqueo por inactividad, por otra pestaña o por 401 retira el visor y revoca su URL.

## 7. Descarga del documento firmado

- Es la acción principal del encabezado cuando el documento está firmado.
- La pantalla dice qué archivo se guarda y que la copia queda en el dispositivo.
- Muestra «Descargando…» y no admite una segunda solicitud.
- Conserva los permisos: sin `document:read` no se ofrece el PDF firmado.
- Un archivo ya descargado queda fuera del control de la aplicación y no se puede revocar.

## 8. Plantillas

Filas en móvil y tableta, y tabla de seis columnas desde 1200 px. El detalle agrupa vigencia, aprobación y huellas. No cambiaron contenido, reglas de firma, campos ni transiciones. El menú «Documentos» abre plantillas (D-07); se mantiene el nombre y la pantalla aclara que los documentos de cada paciente están en su ficha.

## 9. Carga, error y vacío

| Situación | Tratamiento |
|---|---|
| Cargando | Mensaje de carga |
| Sin documentos o sin plantillas | Explicación y acción, si hay permiso |
| Sin coincidencias | Mensaje distinto, con acción para quitar los filtros |
| Error de comunicación | Mensaje y «Reintentar»; no se confunde con una lista vacía |
| Documento no disponible o sin autorización | Mensaje sin datos del paciente |
| PDF abriéndose o con error | Estado en el botón y aviso |
| Falla la ficha del paciente | La lista sigue disponible y se usa el nombre que consta en los documentos |

Las confirmaciones aparecen una sola vez y después de la respuesta del servidor. Si un guardado falla, los datos escritos se conservan.

## 10. Permisos verificados

| Perfil | Resultado |
|---|---|
| Odontólogo | Conserva sus acciones según el estado |
| Solo lectura de documentos | Consulta y descarga; no modifica |
| Administrador sin permisos de documentos | «Sin acceso» a documentos de pacientes; gestiona plantillas sin aprobar |
| Auxiliar | «Sin acceso»; no se envía ninguna consulta de documentos |

No cambiaron roles, guardas, permisos ni contratos.

## 11. Componentes reutilizados

`sn-pdf-frame`, `sn-sheet`, `sn-filter-bar`, `sn-notice`, `sn-state`, `sn-status-badge`, `sn-sticky-actions`, `sn-unsaved-changes`, el bloqueo global de sesión y los tokens de R0. No hay dependencias nuevas.

## 12. Componentes nuevos o modificados

Rutas relativas a `frontend/src/`.

| Tipo | Archivo |
|---|---|
| Nuevo | `app/features/documents/patient/document-patient.component.ts` |
| Nuevo | `app/features/documents/patient/patient-documents.page.html` y `.scss` |
| Nuevo | `app/features/documents/documents-redesign.spec.ts` |
| Modificado | `patient-documents.page.ts`, `document-detail.page.*`, `new-document.page.ts`, `document-status.ts` |
| Modificado | `catalog.page.*`, `template-detail.page.*`, `version-review.page.*`, `rules.page.*` |
| Modificado | `app/shared/util/format.ts`: dos funciones añadidas |
| Modificado | `styles.scss`: clase `.sn-feedback`, que fija a la vista los avisos existentes |
| Prueba ajustada | `patient-documents.spec.ts` y `document-selections.component.spec.ts` |

En esas dos pruebas solo se admite la consulta nueva al catálogo. No cambió ninguna expectativa.

## 13. Pruebas

| Comprobación | Resultado |
|---|---|
| Pruebas nuevas | 38 |
| Suite completa del frontend | 875 de 875, en 79 archivos |
| Pruebas de Documentos tras el último ajuste de estilos | 217 de 217 |
| Build | Correcto, con el aviso previo de 46 bytes de `agenda.page.scss` |

Después de la suite completa solo cambió `version-review.page.scss`; se repitieron las pruebas de Documentos y el build.

## 14. Capturas

225 imágenes en `docs/ux/capturas-r5-2/`: 45 estados en cinco anchos, con respuestas simuladas y datos ficticios. Las mediciones no encontraron desbordes, textos cortados, contraste menor de 4,5:1, texto menor de 12 px ni avisos fuera de la vista. En la lista, el enlace mide menos de 44 px, pero su zona táctil es la fila completa.

## 15. Resoluciones

320 × 568, 375 × 812, 768 × 1024, 1024 × 768 y 1440 × 900. El número del nombre de cada archivo es el ancho. Las capturas de página completa son más altas.

## 16. Limitaciones

| Limitación | Detalle |
|---|---|
| Tipo de documento | Depende del catálogo. Sin permiso para consultarlo se muestra solo la versión. Mejorarlo requiere que el backend lo incluya |
| Consulta de la ficha | Mostrar edad y documento consulta la ficha del paciente. El servidor la audita como acceso, por lo que habrá más registros `PATIENT_VIEWED` |
| PDF de una revisión ya cerrada | Ahora se pide al desplegar la revisión, no al abrir el documento. Se registra como visto solo si se abre |
| Impresión y descarga del visor nativo | Dependen del navegador y no se registran como descarga (limitación de R5.1) |
| Nombre del archivo | Sigue siendo genérico para no exponer datos del paciente en el dispositivo |
| «Nuevo documento» | No avisa de datos sin guardar, igual que en R5.1 |

## 17. Riesgos para R5.3 y R5.4

- El bloque de documentos dentro de la historia y del plan (`linked-documents`, D-09) conserva su diseño anterior hasta R5.4.
- R5.3 debe conservar el regreso a la sección de origen (H-03); hoy se vuelve a Resumen.
- `shortDocument` existe también dentro de la ficha del paciente. Conviene unificarla cuando se modifique esa pantalla.
- Falta validar con el backend real, sin datos clínicos reales.

## Validación final y cierre de R5.2

Fecha: 23/12/2026. Rama `feat/documents-professional-link`, HEAD `bfea902`, con los cambios locales sin commit.

| Comprobación | Resultado |
|---|---|
| Comando | `npm test -- --no-watch`, suite completa en un solo proceso |
| Archivos de prueba | 79 de 79 |
| Pruebas totales | 875 |
| Aprobadas | 875 |
| Fallidas | 0 |
| Omitidas | 0 |
| Build | Correcto, sin errores (`ng build`, con salida en una carpeta temporal) |
| Advertencias | Una, anterior a R5.2: `agenda.page.scss` supera en 46 bytes el límite de 4 kB |

La suite y el build se ejecutaron sobre el código final, incluido el último ajuste de `version-review.page.scss`. Esta ejecución completa la nota de la sección 13. Durante el cierre no cambió código ni pruebas; solo se actualizó este informe.

Sigue sin validarse:

- El comportamiento con el backend real. Las pruebas y las capturas usan respuestas simuladas y datos ficticios.
- La lectura, la descarga y la firma en teléfonos y tabletas físicos.

Las limitaciones de la sección 16 siguen vigentes. R5.3 queda pendiente de diagnóstico e implementación; R5.3 y R5.4 no se han iniciado.
