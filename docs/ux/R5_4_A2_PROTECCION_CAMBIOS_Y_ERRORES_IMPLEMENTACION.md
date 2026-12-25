# R5.4-A2: protección de cambios clínicos y errores de guardado

Fecha: 2026-12-24. Estado: **implementada en frontend local, pendiente de aprobación**. Sin commit.
Alcance: I-06 e I-07 de `R5_4_DIAGNOSTICO_REGISTROS_CLINICOS.md`. R5.4-B y R5.4-C no se iniciaron.

## 1. Diagnóstico de I-06

Ninguno de los seis formularios estaba registrado en el servicio de cambios sin guardar (`UnsavedChanges`), que ya protegía la nota de evolución. Las hojas se cerraban borrando su estado, sin comparar lo escrito. Por eso cambiar de sección, de plan o de página descartaba el texto en silencio.

## 2. Formularios protegidos

| Formulario | Qué cuenta como cambio |
|---|---|
| Hallazgos | Condición o notas de la pieza en pantalla. Mirar piezas o superficies no es un cambio. |
| Diagnósticos | Crear y revisar. |
| Planes | Crear y editar el plan, agregar y editar un ítem, y el motivo de cancelación. |
| Nueva atención | Motivo. |
| Alergias | Agregar y finalizar. Medicamentos usa el mismo componente y queda igual. |
| Anamnesis | Campos, condiciones y una condición a medio escribir. |

## 3. Detección de cambios

Se compara lo que hay ahora con lo que había al abrir (`form-changes.ts`). Deshacer lo escrito vuelve a dejarlo limpio. Un guardado confirmado también. Un error del servidor conserva el texto y la protección.

## 4. Diálogos

- Con cambios: «Continuar editando» o «Salir y descartar».
- Con un guardado en curso: «Esperar aquí» o «Salir sin esperar». Explica que los datos ya se enviaron y que un aviso informará del resultado. No dice que se descartaron.
- Aparece un solo diálogo por intento de salida.

## 5. Navegación protegida

Sección, pieza, plan, atención, resumen, listado, ficha, otro paciente, menú, Atrás, Adelante, Cancelar, Escape, fondo de la hoja, cierre de sesión manual, recarga y cierre de pestaña. En los dos últimos el navegador muestra su propio texto, que no se puede cambiar.

**Cambio respecto a R5.4-A:** cambiar de pieza con texto sin enviar ahora pregunta. Si se descarta, ese borrador se borra. Los borradores por pieza de I-02 siguen vigentes para guardados en curso.

## 6. Integración con R4.2 y R5.1

Se amplió el servicio existente para vigilar varios formularios a la vez. No hay un segundo mecanismo ni dependencias nuevas. Los formularios que ya estaban protegidos no cambian de comportamiento.

## 7. Diagnóstico de I-07

La utilidad `whileOpen` ignora toda respuesta que llega cuando el componente ya no existe, incluidos los errores. Además, en diagnósticos, atenciones, alergias y anamnesis una respuesta tardía podía escribir su error en otro formulario abierto después, o cerrarlo.

## 8. Identidad de las operaciones

`ClinicalWrites` (`clinical-writes.service.ts`) registra cada envío con los datos fijados al empezar: paciente, sección, formulario, operación y, según el caso, pieza, superficie, plan o registro. La pantalla no se vuelve a consultar para saber a qué pertenece. Vive solo en memoria.

## 9. Errores definitivos

Un rechazo del servidor se presenta como «No se guardó». Si el formulario sigue abierto, el error aparece en él y el texto se conserva.

## 10. Resultados inciertos

Se consideran inciertos la pérdida de conexión, los estados 408, 502, 503 y 504, y la falta de respuesta en 60 segundos.

- Se presentan como «Sin confirmar» y piden comprobar el registro antes de volver a guardar.
- No se reenvía nada. Se vuelven a consultar los datos para que se pueda comprobar.
- El plazo no cancela la petición: si la respuesta llega después, se informa.

## 11. Notificaciones después de navegar

`sn-clinical-notices` está en el armazón de la aplicación, encima de la página.

| Dónde está el usuario | Qué ve |
|---|---|
| Historia del mismo paciente | Operación, pieza o superficie, motivo y «Volver al registro». |
| Otro paciente, listado o cualquier otra página | «Un guardado anterior no se completó y requiere revisión.» y «Abrir el registro». Sin paciente, pieza ni tipo de dato. |
| Fuera de la historia original, con éxito | Nada. |

Volver abre el formulario original con lo escrito y el motivo del fallo. Solo ocurre si el usuario lo pide. En la URL va el identificador del paciente y la sección, como ya ocurría.

## 12. Guardados en curso

El botón muestra «Guardando…» y los campos quedan bloqueados para no perder texto escrito durante el envío. No se duplican envíos. Salir no cancela la petición. Un éxito tardío actualiza el resumen y la sección si se trata del mismo paciente.

## 13. Prioridad del bloqueo

Inactividad, cierre manual, cierre en otra pestaña y respuesta 401 actúan de inmediato: no esperan al diálogo, y borran avisos y borradores. Una respuesta posterior se ignora.

## 14. Archivos

En `frontend/src/app/`. Nuevos, en `features/clinical/core/`: `clinical-writes.service.ts`, `clinical-notices.component.ts`, `form-changes.ts`, `clinical-app.testing.ts`, `unsaved-forms.spec.ts`, `late-results.spec.ts`.

Modificados (20):

- `core/navigation/`: `unsaved-changes.service.ts`, `patient-identity.spec.ts`.
- `shared/ui/unsaved-changes.component.ts` y `src/styles.scss`.
- `features/shell/layout/shell.component.{ts,html}`.
- `features/clinical/core/`: `anamnesis-section`, `clinical-entries-section`, `encounters-section`, `encounter-panel` (solo comparte la comparación), `clinical-record.page.ts`, `clinical-errors.ts`.
- `features/clinical/diagnoses/diagnoses-section.component.{ts,html}`.
- `features/clinical/odontogram/odontogram-section.component.{ts,html}`.
- `features/clinical/plans/`: `plans-section.component.{ts,html}`, `plan-item-form.component.{ts,html}`.

## 15. Pruebas

98 pruebas nuevas: 58 de I-06 y 40 de I-07. Los plazos usan temporizadores simulados.

Se ajustaron dos pruebas de identidad de R5.3 en `patient-identity.spec.ts`, porque la aplicación ahora pregunta antes de salir:

- Ambas confirman primero el diálogo.
- La de respuesta tardía comparaba todo el contenido principal. Ahora compara la página del paciente y comprueba por separado que el aviso es neutro y que no aparece ningún dato del otro paciente.

## 16. Suite completa

1094 de 1094 pruebas, 87 archivos. Una ejecución anterior detectó 4 fallos en Documentos, causados por la clase CSS del nuevo aviso; se corrigió el componente, no las pruebas.

## 17. Build

Correcto. Permanece la advertencia previa de tamaño en `agenda.page.scss`.

## 18. Capturas

46 imágenes en `capturas-r5-4-a2/`, con datos ficticios y respuestas simuladas en Chrome sin interfaz.

| Comprobación | Anchos |
|---|---|
| Avisos de I-07 y diálogo de hallazgos | 320, 375, 768, 1024 y 1440 |
| Protección en los otros cinco formularios | 375 y 1440 |

En los avisos y diálogos medidos: sin desplazamiento horizontal, mensaje visible, controles de al menos 44×44 px sin tapar y contraste suficiente.

## 19. Limitaciones

- Al cerrar sesión con un guardado en curso, la petición se interrumpe y su resultado no se puede mostrar después. El servidor pudo haberlo aplicado. Resolverlo requeriría backend.
- Los borradores y avisos se pierden al recargar o cerrar la sesión, porque no se guardan en el navegador.
- Un aviso puede quedar detrás de una hoja abierta hasta que se cierre.
- El plazo de 60 segundos es una decisión técnica, no un requisito.
- No existe edición de hallazgos: el sistema solo agrega registros.
- Falta validar con el backend real, dispositivos físicos, lector de pantalla y el odontólogo.

## 20. Pendientes

**I-05 sigue abierto** y necesita decisión y autorización propias. También R5.4-B, incluido el tamaño táctil de las superficies del odontograma, y R5.4-C.
