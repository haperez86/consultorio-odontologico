# M01. Autenticación

Fecha: 2026-12-25. HEAD `b17224d`. **Estado: PARCIAL** (los tres roles inician sesión; el cambio de contraseña no se probó).

## Probado sin sesión, contra el backend real

| ID | Prueba | Resultado | Evidencia |
|---|---|---|---|
| M01-01 | Abrir `/pacientes` sin sesión | Aprobada: redirige a `/login` | `evidencias/m01/M01-01-ruta-protegida-redirige.png` |
| M01-02 | Abrir `/agenda/nueva` sin sesión | Aprobada: redirige a `/login` | Consola de la prueba |
| M01-03 | Enviar el formulario vacío | Aprobada: valida correo y contraseña | Árbol de accesibilidad |
| M01-04 | Credenciales incorrectas con un correo inexistente | Aprobada: 401 y mensaje genérico «Correo o contraseña incorrectos.» | `evidencias/m01/M01-02-credenciales-incorrectas.png` |
| M01-05 | GET anónimo a las 39 rutas base de la API | Aprobada: 37 responden 401; el webhook, 403; solo la marca pública responde 200 | Peticiones HTTP |
| M01-06 | POST de inicio de sesión sin token CSRF | Aprobada: 403 | Petición HTTP |
| M01-07 | Cabeceras de una respuesta 401 | Aprobada: `no-store`, `nosniff`, `X-Frame-Options: DENY`, cookie `Secure` y `SameSite=Lax` | Petición HTTP |
| M01-08 | Abrir `/firmar` sin enlace | Aprobada: pide el enlace y no muestra datos | Árbol de accesibilidad |

El GET anónimo de M01-05 usa la ruta base de cada controlador; no cubre cada operación por método.

## Con sesión ADMIN, en Edge

| ID | Prueba | Resultado |
|---|---|---|
| M01-09 | Inicio de sesión | Aprobada |
| M01-10 | Recargar | Aprobada: conserva la sesión |
| M01-11 | Cerrar sesión | Aprobada: `/api/auth/me` y pacientes responden 401; Atrás no muestra datos |

## No probado

| Prueba | Motivo |
|---|---|
| Cambio de contraseña | No se cambian contraseñas de cuentas existentes |
| Vencimiento de 30 minutos en el servidor | No se esperó |
| Límite de intentos y bloqueo de cuenta | No se fuerza sobre cuentas existentes |
| Recuperación de acceso (RF-001) | No existe en la aplicación |

## Defectos

| ID | Prioridad | Detalle |
|---|---|---|
| D-M01-01 | P3 | Tras un intento fallido se borra la contraseña y el campo muestra además «Ingresa tu contraseña.», junto al aviso de credenciales incorrectas. Esperado: solo el aviso general. Rol: ninguno. Pasos: M01-04. Propuesta: reiniciar el estado del campo al limpiarlo. |

## Efectos en la base
El intento fallido de M01-04 puede haber dejado un evento de auditoría con el correo sintético.

## DENTIST
Inicio de sesión aprobado (lo hizo el usuario). Bloqueo por inactividad comprobado.

## ASSISTANT (`auxiliar.demo@consultorio.test`)

| ID | Prueba | Resultado |
|---|---|---|
| M01-A01 | Inicio de sesión (lo hizo el usuario) | Aprobada |
