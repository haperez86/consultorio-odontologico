# R4.3 — Ficha del paciente

**Estado:** completado en local el 2026-12-23. Sin commits ni despliegue. Las limitaciones de validación siguen abiertas (sección 15).
**Referencias:** hallazgos P-07, P-08, P-11 a P-14, P-16, P-17, P-19 y P-20 del diagnóstico, y maquetas `propuesta-ficha-*` de `docs/ux/capturas-r4/`.

## 1. Resumen de lo implementado

- La identidad, el teléfono, las acciones y los accesos forman un solo encabezado.
- Las citas pasan del final de la ficha al primer bloque, con la próxima destacada.
- La ficha confirma «Paciente creado» o «Cambios guardados» al llegar desde el formulario.
- Consentimiento, preferencias y representantes comparten un bloque. Desactivar queda al final.
- No cambian permisos, reglas, contratos, backend ni base de datos.

Con dos citas en la ficha y a 375 px, la primera cita se ve completa sin desplazarse. En el diagnóstico estaba a 2,9 pantallas.

## 2. Diseño del encabezado

- Nombre, final del documento, edad y teléfono, que permite llamar. Sin teléfono, lo indica.
- **Diferencia con la maqueta:** el encabezado muestra «CC terminado en 001». El número completo está en «Datos personales y contacto». Responde al pedido de evitar una exposición innecesaria.
- «Nueva cita» es la acción principal y «Editar datos», la secundaria.
- La insignia de estado aparece solo si el paciente está inactivo. Debajo, un aviso da la fecha y el motivo.
- El aviso «Menor de edad sin representante» incluye el botón para registrarlo, si el rol lo permite.

## 3. Organización del contenido

1. Encabezado: identidad, acciones y accesos.
2. Avisos, cuando corresponden.
3. Citas.
4. Datos personales y contacto.
5. Privacidad y autorizaciones.
6. Administración de la ficha.

Desde 1280 px, privacidad ocupa una segunda columna. Los accesos van dentro del encabezado, antes de las citas, como en la maqueta aprobada. En móvil ocupan una sola fila para no alejar la próxima cita.

Los datos opcionales vacíos se nombran en una línea: «Sin registrar: sexo, dirección y ciudad».

## 4. Citas relacionadas

| Grupo | Contenido |
|---|---|
| Próxima cita, o Cita en curso | La primera que todavía puede ocurrir, o la que ya está en recepción o en atención hoy |
| Después | Las siguientes: tres visibles y el resto con un botón |
| Anteriores y canceladas | Completadas, canceladas, reprogramadas, inasistencias y las de hora vencida: tres visibles y el resto con un botón |

- Una cita terminada ya no aparece como próxima (P-08).
- Cada fila es la de Agenda R3: el estado operativo y la respuesta del paciente son dos insignias distintas.
- «Ver cita» abre el detalle existente, y desde allí «Volver al paciente» regresa a la ficha.
- El rango no cambia: 60 días hacia atrás y 60 hacia adelante. La pantalla lo dice.
- «Nueva cita» pasó del bloque al encabezado, con la misma dirección y los mismos permisos.

## 5. Accesos a historia clínica y documentos

- Historia clínica, Documentos y Cuenta son enlaces compactos con icono y nombre, según los permisos existentes.
- No muestran resúmenes ni datos clínicos.
- Los módulos de destino no se modificaron.

## 6. Información administrativa

- «Desactivar paciente» y «Reactivar paciente» están al final, separados de las acciones diarias.
- Si falla la reactivación, el error aparece junto al botón.
- Las cuatro ventanas se conservan: desactivar, representante, consentimiento y preferencia. En móvil, sus botones comparten línea y ya no asoma contenido por debajo (P-14).
- «Historial» mide 44 px de alto (P-17) y las fechas no se parten (P-19).

## 7. Confirmaciones de creación y edición

- El formulario navega a la ficha solo tras la respuesta correcta del servidor y le indica qué se guardó mediante `info` de Angular Router.
- Ese dato existe solo durante esa navegación. No va en la dirección, el historial ni el almacenamiento del navegador.
- Recargar, usar Atrás y Adelante o volver a entrar no repiten el mensaje.
- La ficha consulta de nuevo los datos, así que muestra los valores guardados.
- Si el guardado funciona pero la ficha no carga, se confirma el guardado y se ofrece «Reintentar».

## 8. Componentes reutilizados

`sn-notice`, `sn-state`, `sn-status-badge`, `sn-sheet`, `sn-sticky-actions`, `sn-icon`, `sn-appointment-row`, los botones y los tokens de R0. No se modificó ningún componente compartido ni `styles.scss`.

## 9. Componentes modificados o nuevos

En `frontend/src/app/features/patients/`:

| Archivo | Cambio |
|---|---|
| `patient-detail.page.ts`, `.html` | Nueva organización, confirmación y cambio de ficha seguro |
| `patient-appointments.slot.ts` | Grupos de citas |
| `consent-section`, `preferences-section`, `representatives-section` (`.component.ts`) | Presentación dentro del bloque común |
| `patient.models.ts` | Tipo `PatientSavedInfo` |
| `patient-form.page.ts` | Solo la entrega de la confirmación al navegar |
| `patient-detail.page.scss`, `patient-section.scss` | Nuevos: estilos |
| `patient-detail-flow.spec.ts` | Nuevo: flujo con la aplicación completa |

También se corrigió un caso que podía mostrar datos de otra persona: al saltar en el historial de una ficha a otra, la pantalla conservaba al paciente anterior. Ahora lo retira y descarta las respuestas tardías.

## 10. Pruebas ejecutadas

- Frontend completo: **789 de 789 en 74 archivos** (antes, 760 en 73), en dos mitades.
- Build de producción correcto: 336,58 kB iniciales. Sigue el aviso previo de 46 bytes en `agenda.page.scss`.
- Se introdujeron cuatro defectos a propósito y las pruebas los detectaron. Después se restauraron los archivos.
- En Chrome, con respuestas simuladas: guardar, recargar, Atrás, Adelante, volver a la lista con su búsqueda, abrir una cita y regresar, y bloqueo de sesión.

Pruebas existentes ajustadas:

| Prueba | Motivo |
|---|---|
| Dos del formulario | Ahora exigen también la confirmación que acompaña a la navegación |
| Una del bloque de citas | «Nueva cita» está en el encabezado; se comprueba allí, por rol |

## 11. Capturas generadas

145 imágenes en `docs/ux/capturas-r4-3/`: 29 estados en cinco anchos, con pacientes ficticios.

| Para ver | Abrir |
|---|---|
| Ficha y encabezado | `ficha-*`, `ficha-completa-*`, `nombre-largo-*` |
| Citas | `ficha-una-cita-*`, `citas-*` |
| Privacidad y administración | `privacidad-*`, `administracion-*`, `con-representante-completa-*` |
| Confirmaciones | `creado-*`, `editado-*`, `guardado-fallido-*` |
| Ventanas | `ventana-*` |
| Avisos, vacíos, carga y error | `menor-*`, `inactivo-*`, `datos-incompletos-*`, `cargando-*`, `error-*` |
| Roles | `rol-admin-*`, `rol-odontologo-*`, `rol-auxiliar-*` |

## 12. Resoluciones verificadas

320, 375, 768, 1024 y 1440 px. En las 145 capturas no hay desplazamiento horizontal, textos cortados, contraste inferior a 4,5:1, texto menor de 12 px ni controles menores de 44 px.

## 13. Limitaciones

- Las respuestas fueron simuladas. No se probó con el servidor ni con la base de datos.
- Los roles se validaron en pantalla con los permisos de las migraciones, no con cuentas reales.
- No hubo teléfonos físicos, Safari ni lector de pantalla.
- A 320 × 568 px, la próxima cita asoma en la primera pantalla y requiere un desplazamiento corto.
- La ficha muestra citas de 60 días a cada lado. Un historial completo necesita cambios en el servidor o varias consultas.

## 14. Riesgos pendientes

- «Nueva cita» se ofrece también para pacientes inactivos, como antes. El servidor la rechaza; el detalle está en la sección 15.
- La lista de citas no se actualiza sola: refleja el momento en que se abrió la ficha.
- El ajuste de los botones de las ventanas se aplicó solo en la ficha. Las ventanas de otros módulos pueden conservar el defecto P-14.

## 15. Cierre

Comprobado el 2026-12-23 sobre el código final.

| Comprobación | Resultado |
|---|---|
| Suite completa del frontend | 74 archivos, 789 pruebas: 789 correctas, 0 fallidas, 0 omitidas. Se ejecutó en dos partes (242 y 547) que cubren todos los archivos |
| Build de producción | Correcto: 336,58 kB iniciales |
| Aviso del build | Sigue el exceso de 46 bytes en `agenda.page.scss`, anterior a R4.3 |
| Backend y base de datos | Sin cambios y sin escrituras |

### «Nueva cita» con un paciente inactivo

No se puede crear la cita. El botón está disponible, pero hay dos controles posteriores:

| Paso | Comportamiento | Cómo se comprobó |
|---|---|---|
| Ficha | El botón depende de los permisos de citas, no del estado del paciente | Código y Chrome |
| Formulario de Agenda | Avisa «El paciente está inactivo y no se pueden programar citas.» y no lo selecciona | Prueba automática y Chrome con datos ficticios |
| Intento de guardar | Pide «Selecciona un paciente.» y no envía nada | Chrome con datos ficticios |
| Servidor | Responde 409 «El paciente está inactivo.» | Código, y la prueba `inactivePatientOrServiceIs409` en el informe guardado del 2026-12-21 |

La prueba del servidor no se repitió porque crea esquemas en la base compartida. El botón no se modificó: lleva a un formulario que no se puede completar para ese paciente, y retirarlo es una decisión de producto.

Al reprogramar una cita existente, el servicio no consulta el estado del paciente. Se observó en el código y no se probó.

### Limitaciones que continúan

- No se validó con el servidor real, cuentas reales, teléfonos físicos, Safari ni lector de pantalla.
- Las pruebas de integración con PostgreSQL siguen pendientes.
- Siguen vigentes las demás limitaciones y riesgos de las secciones 13 y 14.
