# R4. Diagnóstico y propuesta de rediseño del módulo Pacientes

**Fecha:** 23/12/2026. **Estado:** diagnóstico terminado; propuesta pendiente de aprobación. No se modificó código de la aplicación.

**Resultado:** el módulo funciona y no se encontraron defectos críticos. Hay siete problemas de prioridad alta. Hacen perder tiempo al buscar, ocultan errores en el móvil o permiten perder datos escritos. La propuesta los resuelve sin tocar permisos, validaciones del servidor ni base de datos.

## 1. Estado actual

### Git al empezar

Rama `feat/documents-professional-link`, HEAD `bfea902`: 130 archivos modificados, 690 sin seguimiento, 0 eliminados y nada preparado para commit.

El inventario `INVENTARIO_GIT_INICIAL_SEGURIDAD_PANEL.md` contaba 120 y 675. La diferencia corresponde a la seguridad del Panel, al bloqueo global de sesión y a sus documentos.

| Fase | Dónde están sus cambios |
|---|---|
| C2, R0, R1, R2 y R3 | `docs/ux` con 88, 101, 147, 47 y 90 capturas; `styles.scss`, `shared/ui`, `features/shell`, `features/dashboard` y `features/agenda` |
| F1 | `backend` (documents y storage) y `features/documents` |
| F2 | `backend` (identity), `features/admin`, pruebas de permisos y `ops` |
| WhatsApp | 4 archivos de `features/messaging` |
| Seguridad de sesión | `core/auth`, `features/auth` y `docs/seguridad` |
| Skills y configuración | `.claude`, `skills-lock.json` y `CLAUDE.md` |

La fase se deduce de la ruta; un archivo puede tener cambios de varias. En `features/patients` ya había 4 archivos modificados por fases anteriores.

### Qué funciona bien y se conserva

- La búsqueda ignora tildes y mayúsculas, y admite varias palabras.
- En las 170 capturas no hay desbordamiento horizontal, texto recortado, texto menor de 12 px ni contraste inferior a 4,5:1, según la medición automática.
- Los campos se apilan en móvil y los botones de guardar quedan siempre a la vista.
- Las tarjetas de Historia clínica, Documentos y Cuenta se pueden tocar en toda su superficie.
- Desactivar pide un motivo y explica que el historial se conserva.

## 2. Pantallas y flujos recorridos

- **Lista:** inicial, búsqueda con y sin resultados, filtro por estado, página 2, sin pacientes, error y carga.
- **Alta:** vacía, con errores, sin contacto, posible duplicado, rechazo del servidor y guardado.
- **Edición:** datos cargados, cambio sin guardar y cancelación.
- **Ficha:** completa, menor sin representante, inactivo, nombre largo, con representante y error.
- **Ventanas de la ficha:** desactivar, representante, consentimiento y preferencia.
- **Navegación:** volver a la lista con el enlace y con Atrás, y recarga.

Se usó la aplicación local ya iniciada, en Chrome, con respuestas simuladas y datos ficticios. No se consultó ni se escribió en la base de datos.

## 3. Componentes inspeccionados

`patient-list.page`, `patient-form.page`, `patient-detail.page`, `patient-appointments.slot`, `representatives-section`, `consent-section` y `preferences-section`. De los compartidos: `sn-filter-bar`, `sn-pager`, `sn-state`, `sn-notice`, `sn-sheet`, `sn-sticky-actions`, `sn-appointment-row` y las insignias. En el servidor solo se leyeron el contrato de Pacientes, sus validaciones y los permisos de las migraciones.

## Resumen de hallazgos

**Defecto** significa que se reprodujo o se comprobó en el código. **Recomendación** es un criterio de diseño.

| ID | Prioridad | Tipo | Hallazgo |
|---|---|---|---|
| P-01 | Alta | Defecto | Al volver a la lista se pierden la búsqueda, el filtro y la página |
| P-02 | Alta | Defecto | En móvil, los errores del formulario quedan fuera de la vista |
| P-03 | Alta | Defecto | Los datos escritos se pierden sin aviso al salir |
| P-04 | Alta | Defecto | Si el servidor rechaza un dato, no se dice cuál |
| P-05 | Alta | Defecto | En móvil, el aviso de duplicado no se ve, pero el botón cambia a «Crear de todos modos» |
| P-06 | Alta | Defecto | Al editar no aparece el nombre del paciente en el título |
| P-07 | Alta | Recomendación | Las citas están al final de la ficha |
| P-08 | Media | Defecto | Una cita ya completada aparece en «Próximas» |
| P-09 | Media | Defecto | A 768 px desaparecen teléfono, nacimiento y edad de la lista |
| P-10 | Media | Defecto | La lista desaparece mientras se busca |
| P-11 | Media | Defecto | Después de guardar no hay confirmación |
| P-12 | Media | Defecto | El teléfono de la ficha no permite llamar |
| P-13 | Media | Defecto | El aviso de menor sin representante no lleva a registrarlo |
| P-14 | Media | Defecto | En las ventanas móviles se ve contenido por debajo de los botones |
| P-15 | Media | Recomendación | «Activo» se repite en todas las filas |
| P-16 | Media | Recomendación | «Desactivar paciente» está junto a «Editar datos» con más peso visual |
| P-17 | Media | Defecto | «Historial» mide 23 px de alto, menos que los 44 aprobados |
| P-18 | Baja | Defecto | Textos: «paciente(s) encontrado(s)», «a. m..» y estado vacío contradictorio |
| P-19 | Baja | Defecto | La fecha de una preferencia se parte y deja «m.» en otra línea |
| P-20 | Baja | Recomendación | Tarjetas dentro de tarjetas y subtítulos dorados en Citas |

No se encontró ningún hallazgo de prioridad crítica.

## 4. Problemas visuales

- **P-15.** La lista muestra activos por defecto, así que una insignia verde por fila no informa y compite con el nombre.
- **P-16.** El rojo de «Desactivar paciente» atrae más que «Editar datos», que se usa mucho más.
- **P-20.** El acceso a tres módulos ocupa tres tarjetas altas con descripción e icono. A 768 y 1024 px queda una sola en la segunda fila. Los subtítulos dorados contradicen lo aprobado en R3.
- **P-19.** Se ve en `ficha-completa-1024`.
- El nombre va en dorado oscuro en cada fila; el dorado deja de señalar lo importante.

## 5. Problemas de usabilidad

### Encontrar al paciente

- **P-01.** Se buscó «ejemplo» con estado Todos, se abrió una ficha y se volvió. La lista regresó vacía de criterios, en Activos y página 1. Ocurre con el enlace, con Atrás y al recargar. La Agenda ya conserva esto en la dirección desde R3.
- **P-10.** Con una respuesta de 400 ms, la tabla se reemplaza por «Cargando pacientes…» en cada búsqueda.
- **P-18.** Un consultorio sin pacientes ve «No se encontraron pacientes con esos criterios», aunque no aplicó ninguno.

### Registrar y editar

- **P-02.** A 375 px, al guardar desde el final del formulario, el primer error queda unos 500 px por encima de la pantalla y el foco no se mueve. Quien pulsa Guardar no ve ninguna reacción. Si solo falta el contacto, el aviso queda por debajo y ningún campo se marca.
- **P-03.** Cancelar, Atrás y el menú descartan lo escrito sin preguntar, tanto en alta como en edición. El bloqueo de sesión a los 5 minutos también cierra la pantalla, según el código ya entregado.
- **P-04.** El navegador no comprueba el formato de teléfono ni de documento. El servidor devuelve la lista de campos con error, pero la pantalla solo muestra el mensaje general. En la prueba, el teléfono «abc» no quedó señalado.
- **P-05.** A 375 px el aviso aparece unos 600 px por debajo de la zona visible. Lo que sí se ve es el botón «Crear de todos modos». El servidor sigue exigiendo justificación, así que no se crean duplicados por error, pero la persona no sabe qué ocurre.
- **P-06.** El título dice «Editar paciente». Solo los campos indican de quién se trata.
- **P-11.** Al guardar se abre la ficha sin ningún mensaje.
- Los campos opcionales están señalados; los obligatorios no se explican. Es un criterio válido si se dice una vez al principio.

### Consultar la ficha

- **P-07.** La primera cita está a esta distancia del inicio:

| Ancho | Pantallas hasta «Próximas» | Alto total en pantallas |
|---|---|---|
| 320 | 4,2 | 5,1 |
| 375 | 2,9 | 3,5 |
| 768 | 1,6 | 2,0 |
| 1024 | 2,1 | 2,6 |
| 1440 | 1,1 | 1,5 |

- **P-08.** A la 1:20 p. m., una cita completada de 8:00 a. m. del mismo día seguía en «Próximas».
- **P-13.** El aviso pide ir a «la sección correspondiente», sin enlace ni botón.

**Prioritario en la ficha:** identidad, teléfono, próxima cita y accesos. **Secundario:** dirección, historial de consentimientos, preferencias y desactivación.

## 6. Problemas responsive

| Ancho | Lista: filas completas a la vista | Observación |
|---|---|---|
| 320 | 1 | Cada tarjeta mide 130 px |
| 375 | 3 | 20 pacientes ocupan 4053 px |
| 768 | 14 | Faltan teléfono, nacimiento y edad (P-09) |
| 1024 | 7 | Nacimiento y teléfono se parten en dos líneas y la fila crece a 70 px |
| 1440 | 11 | Correcto |

- **P-14.** A 375 px, el representante muestra un campo asomando 20 px bajo «Cancelar».
- En alta y edición móviles, los botones y la barra inferior ocupan una parte importante de la pantalla. Guardar y Cancelar pueden ir en la misma línea.

## 7. Diferencias entre roles

Se reprodujeron los permisos que definen las migraciones, sin inventar combinaciones.

| Elemento | ADMIN | DENTIST | ASSISTANT |
|---|---|---|---|
| Ver lista y ficha | Sí | Sí | Sí |
| Crear y editar | Sí | No | Sí |
| Desactivar y reactivar | Sí | No | No |
| Nueva cita | Sí | No | Sí |
| Historia clínica | No | Sí | No |
| Documentos | No | Sí | No |
| Cuenta | Sí | Sí | Sí |
| Registrar representantes, consentimiento y preferencias | Sí | No | Sí |

- La interfaz oculta correctamente lo que cada rol no puede hacer. No hubo pantallas vacías.
- Con ADMIN o ASSISTANT, la zona de accesos queda con una sola tarjeta ancha: «Cuenta».
- Si el odontólogo usa una cuenta que solo tiene DENTIST, no puede corregir un teléfono ni crear una cita. Con ADMIN y DENTIST en la misma cuenta sí puede. Es una regla existente y no se propone cambiarla.
- La autorización real del servidor no se volvió a probar en esta fase.

## 8. Capturas

Hay **179 imágenes** en `docs/ux/capturas-r4/`:

- **170 del estado actual:** 34 escenarios en 320, 375, 768, 1024 y 1440 px. El nombre es `escenario-ancho.webp`; «completa» indica la página entera.
- **9 maquetas de la propuesta:** `propuesta-lista`, `propuesta-ficha` y `propuesta-formulario`, en 375, 768 y 1440 px. No son la aplicación: se dibujaron aparte con los estilos actuales y llevan una nota que lo indica.

| Para ver | Abrir |
|---|---|
| Lista y búsqueda | `lista-*`, `lista-busqueda-*`, `lista-inactivos-*` |
| Vacío, error y carga | `lista-sin-resultados-*`, `lista-inicial-*`, `lista-error-*`, `lista-cargando-*` |
| Alta y edición | `nuevo-*`, `editar-*` |
| Ficha y ventanas | `ficha-*` |
| Roles | `rol-admin-*`, `rol-odontologo-*`, `rol-auxiliar-*` |

## 9. Propuesta de rediseño

Se mantienen la identidad y los tokens aprobados. El criterio es encontrar, reconocer y actuar, en ese orden.

### Lista

1. **Encabezado:** título y «Nuevo paciente» como única acción dorada.
2. **Búsqueda:** primer elemento, a todo el ancho. Al lado, el único filtro que existe: Estado. En móvil sigue dentro de Filtros.
3. **Resumen:** «34 pacientes activos» o «4 resultados para "ejemplo"», con opción de limpiar.
4. **Filas continuas** en todos los anchos, como en la Agenda. Toda la fila abre la ficha y el teléfono llama.
5. **Información por fila:** nombre, documento, edad y teléfono. Desde 1024 px, en columnas; a 768 px, documento bajo el nombre; en móvil, dos líneas. La fecha de nacimiento completa queda en la ficha.
6. **Insignias solo para excepciones:** «Inactivo» y «Menor sin representante».
7. **Búsqueda, estado y página** se conservan al volver y al recargar.
8. **Mientras busca,** los resultados anteriores permanecen atenuados con un aviso accesible.

### Formularios

1. Dos secciones sin caja anidada: Identificación y Contacto, en el orden actual. El correo pasa junto al teléfono, porque la regla exige uno de los dos.
2. Una nota inicial: «Los campos son obligatorios, salvo los marcados como opcionales».
3. En edición, el título lleva el nombre y debajo el documento y la edad.
4. Al guardar con errores, un resumen con enlaces a cada campo recibe el foco. Cada mensaje dice qué hacer.
5. Los errores que devuelve el servidor se muestran en su campo.
6. El aviso de duplicado recibe el foco, permite abrir la ficha existente y deja la justificación junto a «Crear de todos modos».
7. En móvil, Cancelar y Guardar comparten una línea.
8. Al guardar, la ficha confirma «Paciente creado» o «Cambios guardados».

### Ficha

1. **Cabecera de identidad:** nombre, documento, edad y teléfono para llamar, con «Nueva cita» y «Editar datos». La insignia aparece solo si está inactivo.
2. **Accesos compactos** a Historia clínica, Documentos y Cuenta en una sola franja, según permisos. En móvil, filas de 48 px.
3. **Avisos con acción:** «Menor de edad sin representante», con el botón para agregarlo.
4. **Citas** inmediatamente después. Una cita terminada pasa a «Recientes».
5. **Datos personales y contacto.** Los campos vacíos no ocupan espacio, salvo los de contacto.
6. **Privacidad y autorizaciones:** consentimiento, preferencias y representantes en filas, con su acción.
7. **Desactivar** al final, separado de las acciones diarias.

En la maqueta a 375 px, la cita aparece en la primera pantalla y la ficha pasa de 3,5 a 1,9 pantallas. Es una estimación: la maqueta resume los historiales.

### Orden sugerido

| Etapa | Contenido | Hallazgos |
|---|---|---|
| R4.1 | Lista | P-01, P-09, P-10, P-15 y textos |
| R4.2 | Formularios | P-02 a P-06 y P-11 |
| R4.3 | Ficha | P-07, P-08, P-12, P-13, P-14, P-16, P-17, P-19 y P-20 |

## 10. Componentes a reutilizar

De R0: tokens, botones, campos, tipografía e insignias. De R1: `sn-filter-bar`, `sn-notice`, `sn-state`, `sn-sheet`, `sn-pager`, `sn-sticky-actions`, `sn-icon` y `sn-status-badge`. De R3: `sn-appointment-row` y la forma de conservar filtros en la dirección.

## 11. Componentes que podrían necesitar mejoras

- **`sn-sheet` y `sn-sticky-actions`:** corregir los 20 px bajo los botones. Afecta a otras pantallas, así que requiere revisión visual conjunta.
- **`sn-sticky-actions`:** opción de dos botones en línea en móvil.
- **`http-errors`:** lectura de los errores por campo que ya devuelve el servidor.
- **Fila de paciente y resumen de errores:** serían nuevos, pequeños y locales al módulo hasta que otra pantalla los necesite.

## 12. Funcionalidades que no deben modificarse

- Permisos de los tres roles y contratos del servidor.
- Campos, obligatoriedad y reglas de validación.
- Justificación para crear un posible duplicado (RF-007) y motivo de desactivación (RF-006).
- Historial de consentimientos y preferencias, que solo agrega registros (RF-009 y RF-010).
- Orden por apellido, tamaño de página y búsqueda por nombre o documento.
- Contenido de Historia clínica y Documentos: pertenece a R5.
- Bloqueo por inactividad y protección de sesión.
- Un solo odontólogo y una sola sede: no se asignan pacientes a profesionales.

## 13. Limitaciones

- Las respuestas fueron simuladas. No se midió la velocidad real ni con muchos pacientes.
- Los roles se validaron en pantalla con los permisos de las migraciones, no con cuentas reales.
- Se usó Chrome en modo automático. No hubo teléfonos físicos, Safari ni lector de pantalla.
- El rechazo del servidor (P-04) se simuló; que devuelve los campos con error se comprobó en el código.
- La pérdida de datos por el bloqueo de sesión se dedujo del código; no se esperaron los 5 minutos en este formulario.
- Las maquetas son estáticas: muestran orden y jerarquía, no comportamiento.

## 14. Riesgos y preguntas

### Riesgos

- La búsqueda en la dirección incluye el nombre o documento escrito. Quedaría en el historial del navegador de un equipo compartido. **Recomendación:** guardar en la dirección solo estado y página, y mantener el texto en la memoria de la pestaña, borrándolo al cerrar sesión o bloquear.
- Cambiar `sn-sheet` o `sn-sticky-actions` afecta a Agenda, Finanzas y Documentos.
- Algunas pruebas podrían depender de la tabla actual. Solo se ajustarían por cambios visuales, con justificación.

### Decisiones

| Decisión | Recomendación |
|---|---|
| Avisar antes de salir con datos sin guardar | Sí. Es comportamiento nuevo, aunque no cambia reglas |
| Validar en pantalla el formato de teléfono y documento que ya exige el servidor | Sí, con la misma regla |
| Comprobar duplicados al completar el documento, antes de guardar | Dejarlo para después; añade consultas |
| Mostrar próxima o última cita en la lista, u ordenar por otros criterios | Fuera de R4; necesita cambios en el servidor |
| Buscar por teléfono | Fuera de R4; necesita cambios en el servidor |

La dirección admite 200 caracteres en pantalla y 250 en el servidor. No causa errores; solo se deja registrado.
