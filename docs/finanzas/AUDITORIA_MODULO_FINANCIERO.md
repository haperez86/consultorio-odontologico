# Auditoría funcional y técnica — Módulo financiero (Fase financiera 1)

Proyecto: Salud & Estética Dental (Sonrisa) · Rama `feat/documents-professional-link` · HEAD `f4f0d67`
Fecha: 15/12/2026 · Estado: **propuesta para aprobación; no se programó nada**.

> Alcance de esta fase: solo lectura. No se modificó código, no se creó ninguna migración, no se tocó ninguna base de datos, no se importó información del Excel y no se hizo commit, push, merge ni despliegue. El informe **no reproduce nombres ni teléfonos de pacientes**: solo estructura y agregados.
> Fuera del alcance inicial aprobado: contabilidad completa, facturación electrónica DIAN y nómina.

---

## 0. Resumen ejecutivo

1. **El sistema no tiene hoy ninguna capacidad financiera.** No existen pagos, abonos, saldos, ventas, gastos, laboratorios ni reportes. Una búsqueda de `pago`, `abono`, `saldo`, `factura`, `gasto`, `laborator` y equivalentes en `backend/src` y `frontend/src/app` no devuelve nada relacionado. No hay permisos `finance:*` ni eventos de auditoría financieros.
2. **Lo único monetario existente** es el precio de referencia del catálogo de servicios (`service.reference_price`, `service.price_type`), hoy vacío (los 6 servicios sembrados no tienen precio) y sin historial, descuentos, moneda ni precio por paciente.
3. **El plan de tratamiento existe pero no tiene valores** (`treatment_plan`, `treatment_item` sin columnas de dinero). Es el ancla natural del «valor contratado».
4. **El Excel es un control manual sin una sola fórmula**: cinco hojas, 0 fórmulas, todos los totales y saldos son texto o cálculo mental. La hoja de trabajos mezcla en celdas de texto libre varios abonos, saldos, estados y notas.
5. **El proceso real que hay que respetar** (inferido del Excel; a confirmar con el consultorio): lista de precios → trabajo contratado por paciente con valor → abonos parciales sucesivos → trabajo de laboratorio (prótesis) con fechas de impresión y entrega → registro diario de ventas, gastos y pagos a laboratorio.
6. **Recomendación de arquitectura:** un módulo nuevo `finance` que *reutiliza* `patient`, `clinical_record → treatment_plan → treatment_item`, `service` (catálogo y precios), `AuditService`, el modelo de permisos y el patrón append-only (`append_only_reject_change()`). Cuatro conceptos separados y nunca mezclados: **valor contratado**, **pago recibido**, **gasto** y **pago a laboratorio**. Los saldos se **derivan**, no se guardan; los errores se corrigen con asientos compensatorios, no editando.
7. **Mayor riesgo de migración:** los pacientes del Excel se identifican solo por nombre (sin documento), los abonos están en texto libre sin fechas y los totales no son reconstruibles con certeza. Se recomienda **no importar historia de pagos**, sino saldos de apertura revisados fila por fila.
8. **Bloqueante antes de programar:** 26 preguntas al consultorio (sección 10); las críticas son P1–P8.

---

## 1. Inventario del Excel

Archivo auditado: `CONTABILIDAD CONSULTORIO 2026 - copia.xlsx` (20 568 bytes).

> **Discrepancia de ruta:** la instrucción indicaba `docs/insumos/CONTABILIDAD CONSULTORIO 2026.xlsx`. Ese archivo y esa carpeta **no existen**. Se encontró `CONTABILIDAD CONSULTORIO 2026 - copia.xlsx` en la raíz del repositorio y una copia **idéntica byte a byte** en Descargas. Se auditó la de la raíz, que ya está excluida por `.gitignore` (línea 27) y no está rastreada por git. Debe confirmarse que es la versión vigente y no «una copia» desactualizada.

Método: lectura directa del XML del libro (sin abrir ni modificar el archivo). Resultado global: **5 hojas, 0 fórmulas, 0 nombres definidos**.

### 1.1 Hoja `PRECIOS ` (nombre con espacio final)
- Rango A2:B32. Título «PRECIOS CONSULTORIO». Sin encabezados de columna: A = descripción, B = valor en pesos (entero).
- **30 ítems**, valores entre 50 000 y 1 100 000.
- Agrupación observable (por descripción): prótesis removibles (total/parcial convencional, alto impacto Ivostar, híbrida con ganchos metálicos o flexibles, flexible); prótesis fija (Acker 1 y 2 unidades, corona metal-cerámica, corona zirconio, núcleo, provisional); endodoncia (tratamiento de conducto); resinas y carillas (resina desde, carilla resina, carilla cerámica); limpieza y aclaramiento (limpieza, aclaramiento 2 sesiones, aclaramiento intracameral por sesión); ortodoncia (montura de brackets, controles, retiro de brackets + limpieza); extracciones (diente, premolar/molar, cordales, temporales); placas miorrelajantes (estética, convencional); urgencia.
- **Modalidades de precio implícitas** en el texto: «DESDE» (precio mínimo), «UNIDAD», «SESIÓN», «2 UNIDADES», «2 SESIONES». Coinciden con los tipos `FIXED / FROM / PER_UNIT / PER_SESSION` del catálogo actual.
- Hay un error tipográfico en un nombre («POTESIS FLEXIBLE») y mezcla de ortografías («BRAKETS»).

### 1.2 Hoja `PRECIOS LAB.`
- Rango A1:F15. Título «PRECIOS LABORATORIO».
- **14 ítems en la columna A** (los 13 primeros de la lista de prótesis y prótesis fija de `PRECIOS`, más «REPARACIONES»).
- **No hay ningún valor**: ninguna celda fuera de la columna A tiene contenido. El costo de laboratorio por trabajo **no está registrado**.
- Las columnas C–F figuran en el rango pero están vacías (¿una columna por laboratorio?). A confirmar.

### 1.3 Hoja `TRABAJOS`
- Rango A1:G43. Dos bloques: «TRABAJOS SEPTIEMBRE» (filas 4–24) y «TRABAJOS OCTUBRE» (filas 26–43). Encabezados: `PACIENTE · PROCEDIMIENTO · VALOR · ABONOS · TELEFONO · FECHA IMPRESIÓN · FECHA ENTREGA`.
- **39 líneas de trabajo** repartidas en **34 filas de paciente** (un paciente con varias líneas combina celdas: ejemplo, un paciente con 6 líneas).
- Hallazgos de calidad de datos:
  | Hallazgo | Cantidad |
  |---|---|
  | Abonos en texto libre con varios pagos concatenados («200 + 400 + …», con `$`, puntos o comillas inclinadas) | 18 de 39 líneas |
  | Líneas sin abonos registrados | 5 |
  | Línea sin valor | 1 |
  | Valor en texto o con dos cifras sumadas | 2 |
  | Columna «TELEFONO» usada como nota (p. ej. «FAC.») | 2 |
  | Saldo escrito como texto en columna «FECHA IMPRESIÓN» | 1 |
  | Columnas de fecha con algún contenido | 3 de 39 (y con texto de avance, no fechas) |
- Observaciones de proceso:
  - «Procedimiento» describe **varios servicios en una sola línea** («6 resinas + 3 extracciones + 2 prótesis flexibles»), con cantidades, piezas dentales y a veces «HECHO: …» como avance parcial.
  - Aparecen estados en texto dentro de abonos («CANCELADA Y ENTREGADA», «CANCELADO»).
  - Hay filas de personas que no son pacientes por sí mismas (relaciones: «ESPOSA DE …», «HIJA», «PROFE …»).
  - Hay teléfonos repetidos entre pacientes distintos (familias).
  - **Ningún paciente tiene documento de identidad**, solo nombre completo o parcial (algunos solo con un nombre de pila).
  - Hay una columna de valor con **dos importes sumados** («$800000 + $150.000»).
- La suma de las líneas y la de los abonos **no se pudo reconstruir con certeza** por el formato libre; este informe no calcula totales para no inventar cifras.

### 1.4 Hoja `PTES ORTODONCIA`
- Rango A1:D14. Título «PACIENTES ORTODONCIA». Encabezados `NOMBRE · CELULAR · ALAMBRE`.
- **12 pacientes**, 3 sin celular. «ALAMBRE» registra el calibre/tipo del arco actual (p. ej. `#16*22`, `#18`, `#14`, con observaciones como «cuadrado» o «+ topes»).
- **No contiene ningún dato financiero** (ni cuota, ni mensualidad, ni saldo). Es información **clínica** de control ortodóntico. El costo de ortodoncia solo se infiere de `PRECIOS` (montura, controles, retiro).
- Un paciente aparece una vez con mayúsculas y otra con minúsculas (posible duplicado).

### 1.5 Hoja `VENTAS DICIEMBRE`
- Rango A1:O33, **sin ningún dato cargado** (plantilla vacía).
- Tres bloques por mes: **VENTAS** (`DIA 1–31 · PROCEDIMIENTO · VALOR`), **GASTOS** (`CONCEPTO · VALOR`) y **PAGOS LABORATORIO** (`CONCEPTO · VALOR`).
- Inconsistencia: la pestaña dice «DICIEMBRE» y los títulos de los tres bloques dicen «SEPTIEMBRE 2026».
- Sin totales ni fórmulas.
- No indica si «ventas» es lo **contratado** ese día o lo **cobrado** ese día (pregunta crítica P3).

---

## 2. Procesos actuales del consultorio (inferidos del Excel)

> Son inferencias a partir de la estructura. Ninguna está validada con el consultorio.

1. **Lista de precios única** del consultorio y **lista de costos de laboratorio** (hoy sin cifras).
2. **Contratación del trabajo:** a un paciente se le ofrece uno o varios procedimientos con un valor total acordado, que puede combinar varios servicios y no siempre coincide con la suma de la lista (los descuentos se ven en valores no estándar, p. ej. promociones escritas en texto).
3. **Abonos sucesivos:** el paciente paga en partes; el saldo es la diferencia y no se calcula en ninguna parte.
4. **Prótesis con laboratorio:** el trabajo pasa por impresión/toma y entrega (columnas de fecha previstas, casi sin uso) y genera un costo de laboratorio que se paga aparte.
5. **Avance parcial:** se anota qué parte se hizo («HECHO: …»).
6. **Control diario de caja:** ventas del día, gastos y pagos de laboratorio, por mes.
7. **Ortodoncia:** cobros por actos (montura, controles, retiro) y seguimiento clínico del alambre.
8. **Factura:** aparece una referencia a factura en una fila («FAC.»): quizá algunos trabajos se facturan fuera del sistema (P20).

---

## 3. Mapeo Excel ↔ sistema actual

| Concepto del Excel | Entidad/capacidad actual | Estado | Observación |
|---|---|---|---|
| Hoja `PRECIOS` (30 ítems) | `service` (V9): `name`, `category`, `price_type`, `reference_price numeric(12,2)`, `active`; endpoints `/api/services`; pantalla `/servicios` (permisos `service:read/manage`) | **Parcial** | El catálogo tiene 6 servicios generales sin precio. El Excel tiene 30 ítems específicos. No hay historial de precios. |
| Modalidad «DESDE», «UNIDAD», «SESIÓN» | `service.price_type` (`FIXED, FROM, PER_UNIT, PER_SESSION, VARIABLE`) | **Implementado** | Cubre las modalidades observadas. |
| Hoja `PRECIOS LAB.` | — | **Ausente** | No existe laboratorio, costo ni precio de laboratorio. Además el Excel no trae cifras. |
| `PACIENTE` (nombre) | `patient` (V10): `document_type`, `document_number`, nombres, teléfono, estado ACTIVE/INACTIVE | **Implementado** | El Excel no trae documento: emparejar por nombre es ambiguo. |
| `TELEFONO` | `patient` (teléfono) | **Implementado** | Algunos teléfonos del Excel son notas o están repetidos. |
| `PROCEDIMIENTO` | `treatment_plan` + `treatment_item` (V12): `service_id`, `description`, `tooth_code`, `surface`, `planned_sessions`, `status` | **Parcial** | Estructura existe; el Excel agrupa varios servicios por línea y a veces no hay plan clínico. |
| «HECHO: …» (avance) | `treatment_item.status`, `encounter_procedure` (append-only) | **Implementado** (clínico) | El avance clínico real debe venir de atenciones, no del texto del Excel. |
| `VALOR` (valor contratado) | — | **Ausente** | `treatment_item` no tiene valor. |
| `ABONOS` | — | **Ausente** | No existe ningún pago. |
| Saldo | — | **Ausente** | Se debe derivar. |
| `FECHA IMPRESIÓN` / `FECHA ENTREGA` | — | **Ausente** | Correspondería a una orden de laboratorio. |
| Hoja `PTES ORTODONCIA` (`ALAMBRE`) | Parcialmente V20 (`clinical_value_version`: diagnóstico, clases, dientes, tiempo estimado) | **Distinto** | El alambre/control **no es** un dato de V20 ni financiero. Quedaría para un módulo clínico de ortodoncia, fuera de este alcance (P21). |
| `VENTAS` por día | — | **Ausente** | No hay cobros ni informe. |
| `GASTOS` | — | **Ausente** | No hay gastos. |
| `PAGOS LABORATORIO` | — | **Ausente** | No hay laboratorios. |
| Cita / atención asociada | `appointment` (con `service_id`) y `clinical_encounter` (`appointment_id` opcional) | **Implementado** | Sirve para relacionar lo hecho con lo cobrado; el vínculo cita↔ítem de plan no existe. |
| Documentos del paciente | Módulo de documentos V17–V23 | **Implementado** | Independiente; puede relacionarse con el acuerdo económico más adelante. |

### 3.1 Funcionalidades financieras: existentes, parciales y faltantes

| Área | Estado |
|---|---|
| Pacientes | Implementada |
| Catálogo de servicios con precio de referencia | **Parcial** (sin precios cargados, sin historial) |
| Plan de tratamiento | **Parcial** (sin valores) |
| Valor contratado / presupuesto / descuento | **Ausente** |
| Pagos y abonos | **Ausente** |
| Saldo o cartera por paciente | **Ausente** |
| Recibos o comprobantes | **Ausente** |
| Ventas diarias / mensuales | **Ausente** |
| Gastos | **Ausente** |
| Laboratorios, órdenes y precios | **Ausente** |
| Pagos a laboratorio | **Ausente** |
| Reportes financieros (el `DashboardController` es solo operativo, sin dinero) | **Ausente** |
| Auditoría (`audit_event` append-only, `AuditService`) | Implementada, **sin eventos financieros** |
| Permisos | Implementados, **sin permisos financieros** |
| Moneda | **Ausente** (sin columna ni constante; la zona horaria sí está: `America/Bogota`) |

---

## 4. Propuesta de modelo de datos

Principios (derivados de las reglas obligatorias y de los patrones ya existentes en el repositorio):

- **Cuatro conceptos separados**, cada uno en sus tablas: valor contratado, pago recibido, gasto, pago a laboratorio. Nunca en una misma columna «monto».
- **Append-only**: los movimientos no se editan ni se borran (`BEFORE UPDATE OR DELETE` + `BEFORE TRUNCATE` con `append_only_reject_change()`, como V8/V11/V12). Las correcciones son **asientos compensatorios** (anulación/reversa con motivo).
- **Saldo derivado** mediante vistas, nunca almacenado.
- Dinero: `numeric(14,2)` en la base y `BigDecimal` en Java, coherente con `service.reference_price numeric(12,2)`. Moneda única COP, definida como configuración de la clínica (P5).
- Identificadores `uuid` generados en la aplicación; `timestamptz`; FKs `ON DELETE RESTRICT`; permisos explícitos con `GRANT SELECT, INSERT` al rol de la aplicación (regla V7: nada por defecto).
- Trazabilidad: cada fila guarda `created_by`, `created_at` y `source` (p. ej. `MANUAL`, `OPENING_BALANCE`), y cada operación emite un evento en `audit_event` vía `AuditService.record` (obligatorio en transacción), **solo con identificadores, nunca con texto libre sensible**.
- Los nombres siguientes son **propuestos** (no existen aún); la numeración de migraciones continúa en **V21** (la última aplicada es V20).

### 4.1 Reutilizar sin cambios
`patient`, `clinical_record`, `treatment_plan`, `treatment_item`, `encounter_procedure`, `appointment`, `service`, `audit_event`, permisos y roles, `ClinicService.zone()`.

### 4.2 Cambios mínimos a lo existente
- `service`: cargar las **30 ítems** de `PRECIOS` como servicios (categoría, `price_type`, `reference_price`) *una vez aprobado* (P1). Opcional: `service_price_history` append-only (vigencia, precio, usuario) para no perder el precio histórico (P4).
- Moneda: parámetro de clínica (`COP`) en lugar de constante en el código.
- Sin cambios en `treatment_plan` ni `treatment_item` (el valor vive en el acuerdo, no en el plan clínico, para no contaminar el módulo clínico).

### 4.3 Tablas nuevas (propuesta)

**A. Valor contratado**
- `financial_agreement` (cabecera): `id`, `patient_id`, `treatment_plan_id` (nullable), `status` (`ACTIVO`, `CANCELADO`, `CERRADO`), `agreed_at`, `created_by`, `source`.
- `agreement_line` (inmutable): `id`, `agreement_id`, `service_id` (nullable), `treatment_item_id` (nullable), `description`, `quantity`, `unit_amount`, `line_amount`.
- `agreement_adjustment` (descuentos/correcciones, append-only): `id`, `agreement_id`, `kind` (`DISCOUNT`, `INCREASE`, `CANCELLATION`), `amount`, `reason` (obligatoria), `created_by`, `created_at`.
- Valor contratado vigente = Σ líneas ± ajustes.

**B. Pagos recibidos**
- `payment` (append-only): `id`, `patient_id`, `agreement_id` (nullable: anticipo), `amount > 0`, `paid_at` (fecha real del pago), `method` (lista a definir, P6), `reference`, `receipt_number`, `received_by`, `note`, `created_at`, `source`.
- `payment_reversal` (append-only): `id`, `payment_id` UNIQUE, `reason` (obligatoria), `reversed_by`, `reversed_at`.
- Un pago no se edita: se anula y se registra otro.

**C. Gastos**
- `expense_category` (catálogo configurable) y `expense` (append-only): `id`, `category_id`, `concept`, `amount > 0`, `spent_at`, `supplier` (texto o FK opcional), `receipt_ref`, `created_by`.
- `expense_reversal` (misma lógica).

**D. Laboratorios**
- `laboratory` (catálogo): `id`, `name`, `active`, datos de contacto del laboratorio (no del paciente).
- `laboratory_price`: `laboratory_id`, `service_id`/ítem, `cost`, vigencia. (La hoja `PRECIOS LAB.` no trae cifras.)
- `lab_order` (orden de trabajo): `id`, `patient_id`, `agreement_line_id`/`treatment_item_id` (nullable), `laboratory_id`, `description`, `agreed_cost`, `sent_at` (≈ «fecha impresión»), `delivered_at` (≈ «fecha entrega»), `status`.
- `lab_payment` (pagos a laboratorio, append-only): `id`, `laboratory_id`, `lab_order_id` (nullable), `amount > 0`, `paid_at`, `method`, `created_by` + reversa.
- Costo de laboratorio (obligación) ≠ pago a laboratorio (salida de caja).

**E. Lectura (vistas, sin almacenar)**
- `agreement_balance_v`: contratado − pagos no anulados, por acuerdo y por paciente.
- `financial_movement_v`: unión de pagos recibidos (ingreso), gastos (egreso) y pagos a laboratorio (egreso) con tipo, fecha, usuario y referencia → libro diario y base de reportes.
- `patient_receivable_v` (cartera): pacientes con saldo > 0.

### 4.4 Esquema de relaciones
```
patient ─1:1─ clinical_record ─1:N─ treatment_plan ─1:N─ treatment_item ── service
   │                                                          ▲
   ├─1:N─ financial_agreement ─1:N─ agreement_line ───────────┘ (opcional)
   │            │ └─1:N─ agreement_adjustment
   │            └─1:N─ payment ─1:0..1─ payment_reversal
   └─1:N─ lab_order ── laboratory ─1:N─ lab_payment

expense ─ expense_category          (independiente del paciente)
```

---

## 5. Pantallas y flujos de usuario (propuesta)

Siguiendo las convenciones del frontend actual (rutas perezosas por funcionalidad, `authGuard` + guardia de permiso, menú por permiso, marca negra/dorada/blanca, móvil primero y botones ≥44 px). Textos en español.

1. **Ficha / historia del paciente → pestaña «Cuenta»** (`/pacientes/:id/cuenta`): acuerdos con su valor, pagos con fecha, saldo y estado; botones «Nuevo acuerdo» y «Registrar abono».
2. **Nuevo acuerdo:** parte de un plan de tratamiento existente (se importan sus ítems con servicio y valor de referencia, editables y con motivo si difiere) o de líneas libres; muestra total, descuento (con motivo) y valor contratado.
3. **Registrar abono:** monto, fecha, medio, referencia, a qué acuerdo se aplica; confirma y muestra el comprobante/recibo imprimible. No se puede modificar: solo «Anular» con motivo.
4. **Ventas del día / del mes** (reemplaza el bloque VENTAS): libro diario con ingresos recibidos por día y total mensual.
5. **Gastos:** alta, categoría, anulación con motivo; total mensual.
6. **Laboratorios:** catálogo, precios, órdenes por paciente (enviado/entregado) y pagos a laboratorio.
7. **Cartera:** pacientes con saldo, antigüedad, filtros; **sin envío por WhatsApp de información clínica** (regla del proyecto); los recordatorios de pago requieren decisión (P19).
8. **Resumen mensual:** ingresos recibidos, gastos, pagos a laboratorio y neto de caja; el valor contratado se muestra aparte (informativo).
9. **Precios** (reutiliza `/servicios`): carga y mantenimiento de la lista de `PRECIOS`.
10. **Importación asistida** (solo si se aprueba, fase final): vista previa fila por fila con resolución de ambigüedades, nunca automática.

Flujo principal: *Plan de tratamiento → acuerdo con valor → abonos sucesivos → saldo derivado → cierre del acuerdo*; en paralelo *orden de laboratorio → costo → pago a laboratorio*; y *gasto* independiente.

---

## 6. Reglas de negocio y validaciones (propuestas)

1. Los montos son positivos con dos decimales como máximo (o enteros si se decide así, P5); un monto cero o negativo se rechaza.
2. Un pago, gasto o pago a laboratorio **no se edita ni se elimina**: se anula con **motivo obligatorio** y se registra aparte.
3. El saldo se **calcula**; nunca se escribe.
4. Un pago no puede superar el saldo del acuerdo salvo que se registre expresamente como **anticipo** (decisión P9).
5. La fecha del pago es la fecha real; no puede estar en el futuro; una fecha anterior al cierre del mes exige permiso (P11).
6. Un acuerdo cancelado o cerrado no recibe pagos; el saldo a favor se trata explícitamente (devolución, P10).
7. Descuentos y ajustes exigen motivo y usuario; el valor contratado vigente es siempre trazable a sus líneas y ajustes.
8. No se mezclan categorías: el valor contratado no es ingreso; el ingreso es el pago recibido; el costo de laboratorio no es gasto hasta que se paga (criterio a confirmar, P7).
9. Todo movimiento queda en `audit_event` con identificadores, tipo y resultado; **sin texto clínico ni nombres** en el detalle de auditoría.
10. **Permisos financieros nuevos y separados** (`finance:read`, `finance:write`, `finance:void`, `finance:report`, `lab:manage`), validados en el backend; ocultar botones no es seguridad. Quién los recibe (administrador, odontólogo, asistente) es decisión del consultorio (P8).
11. Un paciente inactivo conserva su historial financiero (los pacientes no se eliminan).
12. Aislamiento por paciente: un movimiento solo puede referirse a acuerdos del mismo paciente (FK compuesta, como en V12/V20).
13. No se envía información financiera detallada por canales no aprobados; no se declara cumplimiento legal ni tributario sin validación profesional.
14. Las reglas de IVA/retenciones/facturación **no se implementan** en esta fase.

---

## 7. Riesgos de migración de información

| # | Riesgo | Efecto | Mitigación propuesta |
|---|---|---|---|
| 1 | Pacientes identificados solo por nombre, sin documento; nombres parciales y posibles duplicados (mayúsculas/minúsculas) | Mezclar o duplicar pacientes | Emparejado manual asistido; nunca por coincidencia automática |
| 2 | Abonos en texto libre con varios importes y formatos (`$`, puntos, comillas inclinadas) | Importes mal interpretados | No parsear automáticamente; introducir el saldo de apertura validado por una persona |
| 3 | Sin fechas de pago ni de entrega | No se puede reconstruir el libro diario ni la antigüedad | **No inventar fechas:** cargar saldos de apertura a una fecha de corte |
| 4 | Una línea con varios servicios y un total | Pérdida de detalle o descuadre | Cargar un acuerdo con una línea descriptiva y su total, sin forzar el desglose |
| 5 | Estados dentro del texto («CANCELADA Y ENTREGADA») | Estado erróneo | Registrar manualmente tras revisión |
| 6 | Teléfonos repetidos y filas de terceros (esposas, hijas, «profe») | Pacientes inexistentes o mezclados | Revisión humana; paciente responsable ≠ paciente |
| 7 | Hoja de ventas vacía y con título de otro mes | No hay base para migrar ventas/gastos | No migrar; el módulo parte limpio |
| 8 | `PRECIOS LAB.` sin cifras | Costos de laboratorio desconocidos | Dejar vacío hasta que el consultorio los proporcione |
| 9 | Totales no reproducibles; cero fórmulas | Descuadres con el cálculo mental del consultorio | Conciliación manual del saldo de apertura por paciente |
| 10 | Datos personales y financieros sensibles en un archivo suelto | Fuga o pérdida | El archivo ya está en `.gitignore`; mantenerlo fuera del repositorio, sin copiar contenido a evidencias |
| 11 | Falta de consentimiento o finalidad para tratar estos datos en el sistema | Riesgo legal | Validación profesional (no se declara cumplimiento) |
| 12 | Doble registro durante la transición (Excel y sistema) | Diferencias | Fecha de corte única y periodo de convivencia explícito |

**Recomendación:** no importar. Cargar a mano (o con una herramienta asistida y revisada fila por fila) únicamente **saldos de apertura** por paciente en una fecha de corte, marcados con `source = OPENING_BALANCE`.

---

## 8. Plan de implementación por fases (propuesta, sujeta a aprobación)

Todas las fases con pruebas de backend (append-only, permisos, FKs compuestas, concurrencia, auditoría, reversas), pruebas de frontend, build, y validación en navegador con datos sintéticos. Cada fase se cierra con migración local verificada desde V1 y desde la versión previa, sin `outOfOrder`.

| Fase | Contenido | Migración | Depende de |
|---|---|---|---|
| **F0** | Resolver preguntas críticas (sección 10) y aprobar modelo | — | — |
| **F1** | Catálogo de precios: cargar los 30 ítems tras aprobación, historial de precio opcional, moneda COP en configuración | V21 | F0 |
| **F2** | **Acuerdos (valor contratado)**: tablas A, pantalla «Nuevo acuerdo» desde plan, ajustes con motivo | V22 | F1 |
| **F3** | **Pagos y saldo**: tabla B, «Registrar abono», anulación con motivo, vista de saldo, pestaña «Cuenta», recibo | V23 | F2 |
| **F4** | **Gastos**: categorías y gastos, anulación | V24 | F0 |
| **F5** | **Laboratorios**: catálogo, precios, órdenes, pagos a laboratorio | V25 | F2 |
| **F6** | **Reportes**: libro diario, resumen mensual, cartera | V26 (vistas) | F3–F5 |
| **F7 (opcional)** | Importación asistida de saldos de apertura | — | F3 |

Notas:
- La numeración V21+ es la numeración Flyway; **V20 ya está ocupada** por ortodoncia. Se confirmará antes de cada fase.
- F4 puede ir en paralelo con F2–F3 (superficies disjuntas).
- Cada tabla financiera lleva su prueba de inmutabilidad (UPDATE/DELETE/TRUNCATE) como en V20.
- Cada fase se entrega en commits locales de unidades coherentes; sin push hasta que usted lo decida.

---

## 9. Qué se reutiliza y qué no se duplica

- Reutiliza: pacientes, plan de tratamiento, catálogo de servicios y su pantalla, auditoría, permisos y roles, patrón append-only, convenciones de módulos (`com.sonrisa.<módulo>/{domain,application,persistence,web}`, JdbcClient con SQL explícito) y de frontend.
- No se duplica: la lista de precios (vive en `service`), el avance clínico (vive en atenciones/plan), los datos del paciente ni la información clínica de ortodoncia.

---

## 10. Preguntas que requieren confirmación del consultorio

**Críticas (bloquean el diseño)**
- **P1.** ¿Los 30 ítems de `PRECIOS` pasan a ser servicios del catálogo (más específico) o se mantienen los 6 servicios generales con variantes?
- **P2.** ¿`CONTABILIDAD CONSULTORIO 2026 - copia.xlsx` es la versión vigente? ¿Dónde debe vivir el original (la ruta `docs/insumos/` no existe)?
- **P3.** En la hoja de ventas, ¿«venta» es lo **contratado** o lo **cobrado** ese día? ¿Se reconoce el ingreso al recibir el pago?
- **P4.** ¿Se necesita conservar el historial de precios (precio vigente a la fecha del acuerdo) o basta el precio actual?
- **P5.** Moneda y decimales: ¿todo en pesos colombianos, enteros o con centavos?
- **P6.** ¿Medios de pago a registrar (efectivo, transferencia, tarjeta, otros)? ¿Se guarda número de referencia?
- **P7.** ¿Cuándo se reconoce el costo del laboratorio: al enviar el trabajo, al recibirlo o al pagarlo?
- **P8.** ¿Qué rol (administrador, odontólogo, asistente) puede ver y registrar dinero, anular movimientos y ver reportes?

**Importantes**
- **P9.** ¿Se aceptan pagos anticipados sin acuerdo o superiores al saldo? ¿Cómo se manejan los saldos a favor?
- **P10.** ¿Se devuelven pagos? ¿Con qué trazabilidad?
- **P11.** ¿Se «cierra» el mes/día de caja? ¿Quién puede registrar movimientos con fecha anterior?
- **P12.** ¿Un acuerdo debe nacer siempre de un plan de tratamiento (como exige hoy el formato de ortodoncia) o se aceptan trabajos sin plan?
- **P13.** ¿El descuento se maneja por línea, por total o por promociones nombradas («promo limpieza»)? ¿Quién autoriza?
- **P14.** ¿Quién es el pagador cuando no es el paciente (esposo, madre, representante)? ¿Se registra el responsable de pago?
- **P15.** ¿Cuántos laboratorios trabajan con el consultorio y las columnas C–F de `PRECIOS LAB.` corresponden a uno cada una?
- **P16.** ¿Qué es exactamente «fecha impresión»: impresión/toma de impresión o envío al laboratorio? ¿Y «fecha entrega»: entrega del laboratorio al consultorio o al paciente?
- **P17.** ¿Qué categorías de gasto usa el consultorio?
- **P18.** ¿Se necesita comprobante o recibo imprimible para el paciente? ¿Con numeración consecutiva?
- **P19.** ¿Se desean recordatorios de saldo? ¿Por qué canal y con qué contenido (nunca clínico por WhatsApp)?
- **P20.** ¿Qué trabajos se facturan (referencia «FAC.») y fuera del sistema? Confirmar que la facturación electrónica DIAN sigue fuera del alcance inicial.

**De alcance**
- **P21.** La hoja de ortodoncia (`ALAMBRE`) es clínica: ¿se desea un módulo clínico de control de ortodoncia aparte? No se incluye aquí.
- **P22.** ¿Cobros de ortodoncia por acto (montura, controles, retiro) o por mensualidad? El Excel solo muestra precios por acto.
- **P23.** ¿Los pagos de paciente se concilian con el banco/caja? ¿Hay arqueo diario?
- **P24.** ¿Existen deudas o trabajos anteriores a septiembre que deban considerarse en el saldo de apertura?
- **P25.** ¿Cómo se tratan los trabajos «cancelados» o abandonados con saldo pendiente?
- **P26.** ¿Qué periodo de retención y quién puede consultar los datos financieros de un paciente inactivo? (decisión de política; no se declara cumplimiento legal).

---

## 11. Estado y siguientes pasos

- Estado: **auditoría completa; modelo y plan propuestos; sin código, migraciones ni cambios de base de datos.**
- Esperando: aprobación del enfoque y respuesta a P1–P8 como mínimo para iniciar **F1**.
- Hasta entonces no se programará nada, no se importará el Excel y no se hará commit.

*Fuentes de la auditoría:* estructura del libro Excel (XML), migraciones V1–V20, `service`, `treatment_plan`, `treatment_item`, `audit_event`/`AuditService`, modelo de permisos y patrón append-only del repositorio, y revisión de ausencias por búsqueda en backend y frontend.
