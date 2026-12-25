# R5.3. Historia clínica: identidad del paciente y mejora visual

Fecha: 23/12/2026. Solo frontend, en local y con datos ficticios. Pendiente de revisión.

**La banda de alertas no está aprobada clínicamente.** El odontólogo debe validarla antes de usarla con pacientes reales (sección 24).

## 1. Resumen

Los cuatro pasos están implementados:

1. Los datos de un paciente ya no aparecen ni se guardan en la pantalla de otro (H-12), en Historia, Pacientes, Documentos y Finanzas.
2. La sección y la atención abiertas se conservan con Atrás, Adelante, recarga y regreso desde un documento.
3. La banda muestra cada alergia con su reacción. Las nueve secciones están a la vista desde 768 px.
4. El resumen abre las últimas atenciones y la línea de tiempo abre los registros que el servidor permite identificar.

Suite completa: 961 de 961 pruebas. Build correcto. No se validó contra el servidor real.

## 2. Diagnóstico de H-12

Con el historial del navegador, la pantalla del paciente A seguía abierta con la dirección del paciente B. El nombre y las alertas eran de A; las secciones leían y escribían en B.

La prueba nueva se ejecutó primero contra el código anterior: fallaron 33 de 35 casos, en las siete pantallas afectadas. El detalle de orden y el de laboratorio, que en el diagnóstico estaban por confirmar, también fallaban.

## 3. Causa técnica

Angular reutiliza el componente cuando cambia solo el `:id` de una misma ruta. El identificador se actualizaba, pero los datos se cargaban una única vez, al crear la pantalla.

## 4. Estrategia de identidad

- `IdentityReuseStrategy` crea la pantalla de nuevo si cambia el `:id`, **solo en las rutas marcadas** con `BY_IDENTITY`. Las demás conservan el comportamiento de Angular.
- Con el mismo paciente la pantalla se mantiene, junto con lo que se esté escribiendo.
- Al recrearse desaparecen datos, formularios, diálogos e indicadores anteriores.

## 5. Rutas y componentes cubiertos

| Ruta | Pantalla |
|---|---|
| `/pacientes/:id/historia` | Historia y sus nueve secciones |
| `/pacientes/:id` y `/pacientes/:id/editar` | Ficha y edición |
| `/pacientes/:id/documentos/…` | Lista, nuevo documento y detalle |
| `/pacientes/:id/cuenta` | Cuenta |
| `/finanzas/ordenes/:id` y `/finanzas/laboratorios/:id` | Orden y laboratorio |

## 6. Respuestas tardías

- Las lecturas se cancelan al salir de la pantalla.
- En la línea de tiempo y en la actualización de alertas, cada consulta cancela la anterior: solo vale la última.

## 7. Operaciones de escritura

- Una escritura enviada conserva su paciente original. No se cancela, no se redirige y no se reenvía.
- Si la pantalla ya cambió, su resultado se ignora: no muestra confirmaciones ni errores en la del otro paciente (`whileOpen`).
- Quien sale antes de la respuesta no recibe aviso del resultado. Debe comprobarlo en el paciente original.

## 8. Pacientes

La edición carga los datos de la persona de la dirección. En la ficha, los diálogos y las acciones pendientes no pasan a otra persona.

## 9. Documentos

«Nuevo documento» era la pantalla pendiente de R5.2. Crear un borrador y cambiar de paciente antes de la respuesta ya no lleva al documento anterior con la dirección del otro.

## 10. Finanzas

Cuenta, orden y laboratorio, con sus formularios de abonos, créditos, devoluciones y comprobantes, siguen las mismas reglas. No cambió ningún cálculo ni diseño.

## 11. Conservación de la sección y la atención

- Cada cambio de sección o atención agrega un paso al historial.
- Volver desde un documento regresa a la sección y, si había una abierta, a la atención. Si el documento se abrió desde su lista, vuelve a la lista.
- El aviso de cambios sin guardar también actúa con Atrás y Adelante, y pregunta una sola vez.
- Una sección desconocida o sin permiso abre Resumen.
- Una atención que no pertenece al paciente no se muestra. Aparece «Esta atención no está en la historia de este paciente» y un botón para ver la lista.
- Tras un bloqueo de sesión todo se consulta de nuevo. El bloqueo no espera al aviso.

## 12. Información en la dirección

`?seccion=atenciones&atencion=<identificador>`. Nada más: sin nombres, documentos, teléfonos, filtros ni texto clínico. No se usa `localStorage` ni `sessionStorage`.

## 13. Banda de alertas

- Un bloque por grupo, con cantidad y todos los registros. Nada se pliega, recorta ni resume.
- Si no hay anamnesis, dice «Anamnesis sin registrar».
- Si falla la actualización después de guardar, avisa que las alertas pueden estar desactualizadas y ofrece «Reintentar» (H-13).
- No agrega gravedad ni recomendaciones.

Altura con los mismos datos del diagnóstico:

| Ancho | Antes | Ahora | Maqueta |
|---|---|---|---|
| 320 | 260 px | 216 px | 180 px |
| 375 | 260 px | 194 px | 159 px |
| 768 | 201 px | 149 px | 115 px |
| 1024 | 201 px | 121 px | 93 px |
| 1440 | 149 px | 121 px | 93 px |

Es más alta que la maqueta porque conserva el título y separa cada alergia en su propio recuadro. Con 17 registros de nombre largo ocupa 690 px a 375: no se ocultó ninguno para reducirla.

## 14. Relación entre alergias y reacciones

La reacción está dentro del recuadro de su alergia, entre paréntesis. Sin reacción registrada aparece solo la sustancia. Si los datos incluyeran una alergia finalizada, se señala.

## 15. Resumen y línea de tiempo

**Resumen**
- Últimas tres atenciones; la que está en curso va primero, con «Continuar atención».
- Diagnósticos activos, ítems abiertos y anamnesis enlazan a su sección. Después, los datos administrativos.
- Si falla la lista, el resto sigue disponible.

**Línea de tiempo**
- Agrupada por día, en el orden que entrega el servidor: del más reciente al más antiguo.
- Indica el total. Con filtros, los nombra: «2 registros de: Adendas».

| Registro | Destino |
|---|---|
| Atención, o adenda de una atención | Esa atención |
| Anamnesis, alergia o medicamento | Anamnesis |
| Hallazgo | Odontograma |
| Diagnóstico | Diagnósticos |
| Plan o avance | Plan |
| Otras adendas | Sin enlace |

## 16. Navegación en distintos tamaños

- Desde 768 px las nueve secciones están a la vista: dos filas a 768 y 1024, una a 1440. En móvil sigue el selector.
- Con teclado, las flechas solo mueven el foco; Entrar abre la sección. Así no se consultan secciones de paso.
- 15 estados en cinco anchos: sin desplazamiento horizontal, textos cortados, controles menores de 44 px, letra menor de 12 px ni contraste insuficiente.

## 17. Componentes reutilizados

`sn-state`, `sn-status-badge`, `sn-pager`, `sn-sheet`, `sn-icon`, `UnsavedChanges`, `SessionLock` y los servicios existentes. Sin endpoints ni dependencias nuevas.

## 18. Archivos modificados y nuevos

**Nuevos (8 en `frontend/src/app`)**
- `core/navigation/`: `identity-reuse.strategy.ts`, `while-open.ts`, `patient-identity.spec.ts`.
- `features/clinical/core/`: `clinical-alerts.component.ts`, `last-encounters.component.ts`, `clinical-alerts.spec.ts`, `clinical-location.spec.ts`, `clinical-overview.spec.ts`.

**Compartidos modificados**

| Archivo | Motivo |
|---|---|
| `app.config.ts` | Registra la estrategia de identidad |
| `app.routes.ts`, `patients.routes.ts`, `finance.routes.ts` | Marcan las rutas con identidad |
| `clinical.routes.ts` | El aviso también actúa al cambiar de sección con Atrás |
| `unsaved-changes.service.ts` | Evita una segunda pregunta tras aceptar la salida |
| `tabs.component.ts` | Dos opciones nuevas, desactivadas por defecto. Reportes de Finanzas no cambia |
| `format.ts` | Función para mostrar solo la hora |

**Por módulo:** Historia, 14 archivos más; Documentos, 4; Pacientes, 6; Finanzas, 10. Son las reglas de las secciones 6 y 7, más los cambios visuales de Historia.

**Pruebas anteriores modificadas: 2**
- `encounter-leave.spec.ts`: Atrás desde una atención vuelve ahora a la lista, no sale de la historia. Al regresar, la atención se recupera sola.
- `patient-documents.spec.ts`: el enlace a Ortodoncia abre ahora esa sección.

## 19. Pruebas

| Archivo | Casos | Cubre |
|---|---|---|
| `patient-identity.spec.ts` | 35 | H-12, escrituras y los cuatro módulos |
| `clinical-location.spec.ts` | 19 | Dirección, historial, permisos, bloqueo y `401` |
| `clinical-alerts.spec.ts` | 10 | Banda y secciones |
| `clinical-overview.spec.ts` | 22 | Resumen y línea de tiempo |

- 86 pruebas nuevas. Total: 961 aprobadas en 83 archivos, sin omitidas (antes, 875 en 79).
- Build: 337,31 kB iniciales. Una advertencia anterior a R5.3: `agenda.page.scss` supera su límite en 46 bytes.
- **La suite es sensible a la carga del equipo.** De seis ejecuciones completas con los cuatro pasos implementados, cuatro tuvieron entre 1 y 10 fallos, todos por el límite de 5 segundos y en pruebas distintas cada vez. En ese período se midió el antivirus ocupando la CPU, que es la causa probable; una de las ejecuciones usó 4 procesos en lugar de 8. Las dos con el equipo libre pasaron completas, incluida la final. Las pruebas nuevas aumentan esa carga.

En Chrome se comprobó el cambio entre Ana Martínez (PAT-001) y Carlos Rodríguez (PAT-002), ambos ficticios. En 48 muestras durante cambios rápidos no hubo mezclas.

## 20. Capturas

85 imágenes en `docs/ux/capturas-r5-3/`:

- 75: quince estados en cinco anchos (320, 375, 768, 1024 y 1440).
- 8: secuencia de cambio de paciente, Atrás y Adelante (`cambio-1` a `cambio-4`).
- 2: aviso de alertas desactualizadas.

## 21. Limitaciones

Requieren cambios en el servidor y no se hicieron:

- La línea de tiempo no identifica a qué pertenece una adenda que no es de una atención, ni a qué plan pertenece un avance.
- Los títulos son genéricos y los documentos no aparecen en la línea.

Otras:

- `/agenda/nueva?patientId=…` también carga el paciente una sola vez. Muestra y guarda el mismo paciente, aunque la dirección pueda indicar otro. Agenda está fuera de alcance y no se modificó.
- La protección ante guardados tardíos se comprobó desactivándola: la prueba de «Nuevo documento» falla, como debe. La de alergias no llega a detectarlo, porque Angular ya impide el efecto visible.

## 22. Riesgos

- Una ruta nueva con datos de una persona debe marcarse con `BY_IDENTITY`; no es automático.
- Atrás recorre ahora secciones y atenciones: hacen falta más pasos para salir de la historia.
- Recargar o volver consulta de nuevo y deja los registros de lectura habituales en auditoría.
- Las pruebas pueden fallar por tiempo en un equipo cargado (sección 19).

## 23. Validaciones que requieren el servidor real

- Respuesta para una atención de otro paciente. El código filtra por historia y devuelve `404`; se probó con una respuesta simulada.
- Permisos de ADMIN, DENTIST y ASSISTANT con cuentas reales.
- Volumen y orden reales de la línea de tiempo.

Tampoco se probaron teléfonos físicos, Safari ni lector de pantalla.

## 24. Validación clínica pendiente

El odontólogo debe confirmar, con la banda en pantalla:

1. Que cada alergia y su reacción se leen sin confusión.
2. Que el orden (alergias, medicamentos, condiciones) es adecuado.
3. Que «Sin alergias registradas» y «Anamnesis sin registrar» no se confunden.

Hasta entonces no debe usarse con pacientes reales. R5.4 no se inició.
