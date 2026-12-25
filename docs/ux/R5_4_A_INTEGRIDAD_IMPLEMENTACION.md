# R5.4-A: integridad del odontograma y de los planes de tratamiento

Fecha: 2026-12-24. Estado: **implementada en frontend local, pendiente de aprobación**. Sin commit.
Alcance: I-01 a I-04 de `R5_4_DIAGNOSTICO_REGISTROS_CLINICOS.md`. R5.4-B y R5.4-C no se iniciaron.

## Causas y soluciones

| ID | Causa comprobada | Solución |
|---|---|---|
| I-01 | El `<select>` de superficie recibía su valor antes de que existieran sus opciones y quedaba en la primera, «Pieza completa». El estado interno sí era correcto. | La opción marcada se calcula desde la misma selección que construye el envío. Campo, texto y figura usan el nombre completo de la superficie. |
| I-02 | Un único formulario servía para todas las piezas. Al cambiar de pieza solo cambiaba el número. | Un formulario por pieza y paciente, con su texto, su progreso y sus mensajes. |
| I-03 | Las consultas anteriores no se cancelaban: una respuesta tardía reemplazaba a la vigente. Una pieza que faltaba en la respuesta se dibujaba «sin hallazgos». | Cada consulta cancela la anterior. Una respuesta incompleta o de otra dentición es un error. |
| I-04 | El detalle del plan se aplicaba sin comprobar a qué plan pertenecía, y los formularios escribían en «el plan en pantalla». Un guardado tardío cerraba el formulario de otro plan. | Se cancela la consulta anterior y se comprueba el identificador. Cada formulario recuerda su plan y escribe solo en él. |

## Comportamiento resultante

- Al volver a una pieza se recupera lo que se había escrito en ella. Se guarda solo en memoria: desaparece al salir de la sección, cambiar de paciente o cerrar la sesión.
- Un guardado enviado conserva su pieza o su plan aunque se seleccione otro. No se reenvía nunca de forma automática.
- Si ese guardado falla, el aviso nombra la pieza y la superficie, o el plan, y no aparece dentro del formulario de otro.
- Si se guarda un hallazgo pero falla la actualización posterior, se conserva lo confirmado y se avisa de que puede estar desactualizado, con la acción «Actualizar».
- Al cambiar de plan se retira el anterior y se muestra «Cargando plan…».

## Límites y decisiones

- **No existe la edición de hallazgos.** El sistema agrega registros nuevos y conserva los anteriores. La prueba pedida se aplicó a registrar sobre una superficie que ya tenía un hallazgo.
- Si se vuelve a una pieza eligiendo otra superficie, la condición se vacía cuando no es aplicable a ella. Las notas se conservan.
- Por usar el mismo mecanismo, también quedan resueltos I-08 (odontograma desactualizado tras guardar) y la parte de I-09 que afecta al filtro de planes. El filtro de diagnósticos sigue pendiente.
- I-05, I-06 e I-07 no se abordaron: salir de la sección con texto sin guardar **sigue sin avisar**, y un fallo que llega después de cambiar de sección tampoco se avisa.
- La sección 8 de la solicitud llegó cortada en «Protección de escrituras: Al». Se aplicaron las reglas de escritura definidas para I-02.

## Pruebas

| Comprobación | Resultado |
|---|---|
| Pruebas nuevas antes del cambio | 28 de 34 fallaban y reproducían los defectos |
| Pruebas nuevas después (con una añadida en la revisión) | 35 de 35 |
| Suite completa del frontend | 996 de 996, en 85 archivos |
| Compilación | Correcta. Aviso de tamaño en `agenda.page.scss`, ajeno a esta etapa |
| Navegador, respuestas simuladas | Todos los flujos correctos en 320, 375, 768, 1024 y 1440 px, sin desbordes |

Todos los datos son ficticios. **No se validó contra el servidor real, ni en dispositivos físicos, ni clínicamente.** Los tamaños del odontograma no cambiaron: siguen pendientes para R5.4-B.

## Archivos

En `frontend/src/app/features/clinical/`:

- `odontogram/odontogram-section.component.ts`, `.html` y `.scss`; `odontogram/odontogram.models.ts`
- `plans/plans-section.component.ts`, `.html` y `.scss`
- Nuevos: `odontogram/odontogram-integrity.spec.ts` y `plans/plans-integrity.spec.ts`

Capturas: `docs/ux/capturas-r5-4-a/` (22).
