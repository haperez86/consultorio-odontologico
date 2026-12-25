# Protección global de sesión e inactividad

Fecha: 23 de diciembre de 2026. Alcance: solo frontend, en local. Sin cambios en backend, contratos, permisos ni base de datos.

**Resultado.** A los 5 minutos sin interacción real, o ante un `401`, la aplicación retira toda la interfaz, cancela las consultas y exige iniciar sesión de nuevo.

**Validado con un servidor simulado.** No se ha comprobado contra el backend real (sección 9).

## 1. Diagnóstico

| Aspecto | Situación anterior |
|---|---|
| Inactividad | Solo el Panel pausaba sus consultas. Los datos seguían en pantalla en todos los módulos |
| `401` | El interceptor limpiaba el usuario e iba a `/login`, pero no cancelaba lo pendiente. Los datos seguían visibles mientras cargaba esa pantalla |
| Recarga | `/api/auth/me` recuperaba la sesión si el servidor aún la aceptaba (30 minutos), sin pedir credenciales |
| Cerrar sesión | Esperaba al servidor antes de retirar los datos |
| Reautenticación | No existe un endpoint propio. Se usa el inicio de sesión actual |
| Datos en memoria | Signals de cada pantalla, que se destruyen con ella. Solo `AppointmentOrigin` conservaba una ruta que puede llevar el identificador de un paciente |
| Almacenamiento del navegador | Sin datos personales ni clínicos |
| Caché HTTP | La API ya responde `no-store`. `index.html` no contiene datos. No hay service worker |

## 2. Arquitectura de la solución

| Pieza (`frontend/src/app/`) | Función |
|---|---|
| `core/auth/user-activity.service.ts` | Único detector de inactividad. El Panel dejó de tener el suyo y usa este |
| `core/auth/session-lock.service.ts` | Único cierre: inactividad, `401`, «Cerrar sesión» y cierre en otra pestaña |
| `core/auth/browser-store.ts` | Dos marcas en `localStorage`: hora de la última interacción y motivo del cierre |
| `app.ts` | Mientras hay bloqueo no monta ninguna pantalla. Los datos salen del DOM, no quedan detrás de una capa |
| `core/auth/auth.interceptor.ts` | Cancela las consultas protegidas al cerrar y delega el `401` en el cierre |
| `core/auth/auth.guards.ts` | No consulta la sesión si está bloqueada o si superó el plazo |

Orden del cierre: se detiene el detector, se guarda el motivo, se retira la interfaz, se borra el usuario, se cancelan las consultas, se cierra la sesión en el servidor (salvo que ya no exista) y se abre `/login`.

## 3. Tiempo de inactividad

- Plazo: 5 minutos (`IDLE_MS`).
- Cuentan: clic, toque, rueda y teclado.
- No cuentan: mover el ratón, enfocar la ventana, volver a la pestaña, temporizadores, consultas, eventos creados por código, teclas repetidas, ni Control, Alt, Mayús y Meta solas.
- Si el equipo estuvo suspendido, el plazo se comprueba al volver. La primera interacción tardía no evita el bloqueo.
- El uso en una pestaña mantiene activas las demás.
- El plazo del servidor (30 minutos) no cambió.

## 4. Tratamiento de `401`

- Cierra de inmediato, aunque el usuario esté activo.
- Varios `401` simultáneos producen una sola limpieza y una sola navegación. No hay reintentos.
- El `403` no cierra la sesión.
- El `401` del inicio de sesión, de `/api/auth/me` y de la firma pública (`/api/public/`) lo gestiona cada pantalla. Antes, el de la firma pública llevaba a `/login`.

## 5. Limpieza de estados sensibles

- Se destruyen el menú, los diálogos, los paneles y la pantalla abierta, con sus datos.
- Las consultas pendientes se cancelan. Una respuesta tardía se descarta.
- `AppointmentOrigin` vuelve a su valor inicial.
- Se conservan el nombre del consultorio y la zona horaria, que no son sensibles.
- Queda en memoria la última ruta con el identificador del usuario, para devolverlo a su pantalla. Otra persona que inicie sesión no la recibe.

## 6. Recuperación mediante autenticación

- Solo un inicio de sesión correcto recupera el acceso. Los datos y permisos se consultan de nuevo.
- Clics, Atrás, Adelante, recargar, abrir una ruta o volver a la pestaña no recuperan nada.
- El bloqueo cierra la sesión en el servidor. Si ese cierre no llega, por ejemplo sin conexión, la marca local también impide recuperar la sesión al recargar.
- El inicio de sesión espera a que termine un cierre en curso (máximo 8 segundos), para que su respuesta no anule la sesión nueva.
- Si la pantalla de inicio de sesión no puede cargar, queda el aviso «Sesión bloqueada», sin datos.

## 7. Módulos protegidos

Panel, Agenda, detalle de cita, Pacientes, ficha, Historia clínica, Documentos, documentos del paciente, Finanzas, cuenta del paciente, Servicios, Profesionales, Administración y WhatsApp. La protección está en la raíz: un módulo nuevo queda cubierto sin código adicional.

`/firmar` es pública y no tiene sesión, por lo que no se bloquea.

## 8. Pruebas ejecutadas

| Prueba | Resultado |
|---|---|
| Pruebas unitarias y de integración del frontend | 691 de 691, en 70 archivos |
| Build de producción | Correcto. Un aviso previo: `agenda.page.scss` supera 46 bytes el presupuesto de 4 kB |
| Chrome, 12 pantallas de los 10 módulos | Bloqueo a los 5 minutos simulados con el ratón en movimiento. Ningún dato en el DOM |
| Atrás, Adelante, recargar y ruta directa | Siempre `/login`, sin consultas |
| Clave incorrecta y correcta | Solo la correcta recupera el acceso |
| `401` con una respuesta retenida que llega después | Sin datos y sin consultas posteriores |
| Toque, teclado y rueda | Mantienen la sesión. Un clic creado por código no |
| Dos pestañas, pestaña oculta y sin conexión | Correcto |
| 320, 375, 768, 1024 y 1440 px | Sin desplazamiento horizontal. Controles de 44 px. En 320×568 hay 9 px de desplazamiento vertical |

El reloj de Chrome se aceleró 60 veces y el servidor fue simulado, con datos sintéticos. Capturas en `docs/seguridad/capturas/`.

**Ajustes en pruebas existentes.** Una prueba del Panel esperaba 40 minutos antes del `401`. Ahora espera 4, porque a los 5 actúa el bloqueo global. Se añadió `src/test-setup.ts`, que limpia `localStorage` entre pruebas, y se registró en `angular.json` y en los `tsconfig`.

## 9. Limitaciones y riesgos pendientes

| Pendiente | Detalle |
|---|---|
| Backend real | Falta comprobar el cierre, el vencimiento a los 30 minutos y el nuevo inicio de sesión contra el servidor |
| Trabajo sin guardar | Al bloquearse se pierde lo escrito y no guardado. No hay aviso previo. Requiere una decisión |
| Guardado en curso | Si el bloqueo coincide con un guardado, el servidor puede completarlo aunque la pantalla no lo confirme |
| PDF y descargas | Un PDF abierto en otra pestaña, un archivo descargado o una impresión quedan fuera del bloqueo |
| Leer un PDF dentro de la página | El navegador no informa de la interacción dentro del visor. Tras 5 minutos de lectura la sesión se bloquea |
| Pestaña oculta | El navegador puede retrasar el temporizador hasta cerca de un minuto |
| Direcciones en el historial | Conservan identificadores internos de pacientes, no nombres |
| Marca local | Quien borre `localStorage` tras un cierre que no llegó al servidor podría recuperar la sesión hasta que venza |
| Dispositivos | Sin prueba en teléfono físico ni con lector de pantalla |

El bloqueo es una capa adicional. La autorización sigue en el backend.
