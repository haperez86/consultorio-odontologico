# Validación manual en navegador — módulo financiero (2026-12-16)

Entorno aislado: frontend 4300 -> backend 8091 -> BD `sonrisa_v22_chrome`. Datos 100 % sintéticos. Navegador real (Claude in Chrome), recorridos hechos por la interfaz. Las capturas son JPEG con extensión .png (así las entrega la herramienta).

## Recorridos

| # | Recorrido | Estado | Evidencia / notas |
|---|---|---|---|
| 1 | Iniciar sesión (DENTIST) | APROBADO | 01 |
| 2 | Menú Finanzas | APROBADO | 02 (5 tarjetas: cuenta, gastos, laboratorios, reportes, configuración) |
| 3 | Medio de pago, categoría de servicio, categoría de gasto | APROBADO | 03a, 03 |
| 4 | Orden con tarifa validada | APROBADO | 04a (tarifa propuesta y validada desde Servicios), 04, 04b. Solo se ofrecen servicios con tarifa validada |
| 5 | Asociar procedimiento del plan | APROBADO | 05 («Procedimiento del plan: Resina pieza 16 (demo)») |
| 6 | Abono parcial (comprobante) | APROBADO | 06. RC-000001 por 100.000. El comprobante es el RC interno (botón «Comprobante»); el formulario de abono no admite adjuntar archivo |
| 7 | Segundo abono, otro pagador | APROBADO | 07. RC-000002 por 50.000, pagador «Tercero Pagador Demo (Hermano)» |
| 8 | Saldo pendiente | APROBADO | 08. 300.000 - 100.000 - 50.000 = 150.000 |
| 9 | Revertir con motivo | APROBADO | 09. RC-000002 queda visible como «Revertido» con motivo, usuario y fecha; saldo vuelve a 200.000 |
| 10 | Devolución | APROBADO | 10, 10b. Hubo que «Liberar asignación» de RC-000001 (100.000 pasan a sin aplicar), devolver 30.000 y reaplicar 70.000 |
| 11 | Gasto con adjunto PDF | APROBADO | 11. GA-000001 por 45.000, categoría Insumos de prueba, «Ver adjunto» |
| 12 | Crear laboratorio | APROBADO | 12 |
| 13 | Trabajo de laboratorio con costo vinculado a la orden | APROBADO | 13. Costo 120.000 en OT-000001 |
| 14 | Pago parcial a laboratorio y anulación | APROBADO | 14. LP-000001 por 50.000 vigente; LP-000002 por 20.000 anulado con motivo y visible |
| 15 | Saldo del laboratorio | APROBADO | 15. Costo 120.000 / pagado 50.000 / pendiente 70.000 (el anulado no cuenta) |
| 16 | Reportes | APROBADO | 16a-16c (ver cuadre abajo). «Utilidad neta» solo aparece como «No disponible», nunca como cifra |
| 17 | Exportar a Excel | APROBADO | 17. Descargas verificadas leyendo el zip: `reporte-cartera_2026-12-16.xlsx` y `reporte-resumen_2026-12-01_2026-12-16.xlsx`. Una hoja, números como valores numéricos, sin fórmulas, UTF-8 correcto. Solo se probaron esos dos de los seis reportes |
| 18 | Permisos ASSISTANT | APROBADO | 18a-18d. Ver detalle |
| Extra | Doble clic en «Registrar abono» | APROBADO | 06: un solo pago (RC-000001) |
| Extra | Sobreasignación | APROBADO | 07a: «Supera el saldo pendiente de la orden.» y el botón queda deshabilitado (bloqueo del lado cliente; el rechazo del servidor no se vio por la UI) |
| Extra | Móvil 390 px | APROBADO (emulado) | 19. `resize_window` no cambió el viewport (siguió en 1272 px), así que se emuló con dos iframes de 390 px del mismo origen. Sin desbordamiento horizontal del documento en cuenta ni reportes (scrollWidth 375 de 390 con barra). Pestañas y tablas hacen scroll horizontal dentro de su contenedor |

### Cuadre de reportes (período 01-16/12/2026)
Acordado 300.000 · Recibido 150.000 · Reversiones 50.000 · Devoluciones 30.000 · Neto 70.000 · Gastos 45.000 · Pagos a laboratorio 50.000 · Resultado de caja -25.000 · Por cobrar 230.000 · A favor 0 · Por pagar a laboratorios 70.000. Coincide con lo registrado, con el libro de caja (entradas 170.000, salidas 195.000), gastos por categoría, laboratorios, órdenes y cartera. La entrada de 170.000 y la salida de 195.000 incluyen la anulación del LP-000002 (20.000 en ambos lados); el neto cuadra.

### Permisos (asistente@lab.test)
- UI: Finanzas muestra solo «Cuenta de un paciente». Puede registrar abono (RC-000003 por 30.000) y ve saldos. No ve Nueva orden, Revertir, Liberar asignación, Devolución, costos de laboratorio ni cambio de estado.
- `/finanzas/gastos`, `/finanzas/laboratorios`, `/finanzas/reportes` y `/finanzas/configuracion` redirigen a «Sin acceso».
- Solo por API desde la sesión del asistente (no por UI): GET expenses, laboratories y reports/summary devuelven 403; POST reverse, refunds y release devuelven 403.

## Defectos y observaciones

| ID | Prioridad | Descripción | Pasos |
|---|---|---|---|
| D1 | Baja | «Resultado de caja» y «Neto» del libro de caja se muestran como `-25000`, sin formato de moneda, mientras el resto usa `$ 45.000` | Reportes > Resumen y Libro de caja con egresos > ingresos |
| D2 | Media (decisión de negocio) | Con `allow-credit=false`, «Liberar asignación» dice que el dinero «vuelve a ser saldo a favor» y lo crea. Parece contradecir la configuración y RF-107 | Cuenta > Liberar asignación en RC-000001 |
| D3 | Baja | Quien propone una tarifa puede validarla él mismo. No hay segregación de funciones (puede ser lo deseado) | Servicios > Tarifas > Proponer > Validar con el mismo usuario |
| D4 | Baja | La bitácora de la orden solo muestra CREATED; no registra la asociación del laboratorio | Orden > Asociar laboratorio > ver Bitácora |
| D5 | Baja (UX) | En móvil la tabla del libro de caja es muy angosta: «Efectivo de prueba» se parte en 3 líneas | Reportes > Libro de caja a 390 px |
| D6 | Info | El formulario de abono no permite adjuntar comprobante externo; el comprobante es el RC interno | Cuenta > Registrar abono |
| D7 | Info | `resize_window` no cambió el tamaño real de la ventana en este entorno | Prueba móvil |

## Datos sintéticos creados
- Paciente «FINANZAS PACIENTE DEMO» (documento DEMOFIN001), id `f9cc4ebd-d29b-462b-bf06-5c37e350384e`, con historia clínica y plan «Plan DEMO finanzas» con 2 ítems. **Creado por API** (no por la UI) como permitía el encargo.
- Tarifas validadas: Resinas 300.000 y Limpiezas 80.000. Ambas por la UI.
- Medio de pago `EFECTIVO_PRUEBA`; categoría de servicio `ODONTO_GENERAL_PRUEBA`; categoría de gasto `INSUMOS_PRUEBA`.
- Orden OT-000001 (300.000).
- Pagos RC-000001 (100.000, parcialmente liberado y devuelto 30.000), RC-000002 (50.000, revertido), RC-000003 (30.000, asistente).
- Devolución de 30.000 sobre RC-000001.
- Gasto GA-000001 (45.000, con adjunto PDF sintético).
- Laboratorio «Laboratorio Demo Prótesis»; costo 120.000.
- Pagos LP-000001 (50.000) y LP-000002 (20.000, anulado).

Estado final: acordado 300.000, aplicado 100.000, pendiente 200.000, saldo a favor 0, devuelto 30.000.

## No probado
- Rechazo de sobreasignación por el servidor desde la UI.
- Exportación de los otros cuatro reportes.
- Aviso de posible duplicado.
- Entrega con saldo (WARN/BLOCK).
- Ajustes de valor, cambios de estado de la orden y anulación de gastos.
- Rol ADMIN (`admin.v22@lab.test`) no usado; todo se hizo con DENTIST y ASSISTANT.
