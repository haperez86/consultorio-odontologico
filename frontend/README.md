# Sonrisa — Frontend (Angular 22)

Aplicación web de Sonrisa (primer piloto: Salud & Estética Dental). Angular CLI 22.3.1, TypeScript estricto, SCSS, componentes standalone, sin zone.js (zoneless), pruebas con Vitest (runner por defecto del CLI).

## Requisitos
Node 24.x y npm 11.x. Instalar dependencias: `npm install`.

## Comandos
| Acción | Comando |
|---|---|
| Desarrollo (http://localhost:4200, proxy `/api` → `http://localhost:8080`) | `npm start` |
| Pruebas (una sola pasada, sin watch) | `npm test` |
| Pruebas en modo watch | `npx ng test` |
| Compilación de producción (`dist/`) | `npm run build` |

El backend debe estar en `http://localhost:8080` para el login real (ver `../backend`). `proxy.conf.json` mantiene el mismo origen: el navegador solo habla con `:4200`.

## Autenticación
- Sesión por **cookie HttpOnly** emitida por el backend; el frontend **no guarda tokens** ni datos de sesión en `localStorage`/`sessionStorage` (el usuario vive en memoria, en signals de `SessionService`).
- CSRF: `provideHttpClient(withXsrfConfiguration({ cookieName: 'XSRF-TOKEN', headerName: 'X-XSRF-TOKEN' }))`.
- `authInterceptor`: envía credenciales a `/api/*` y, ante un 401 inesperado, limpia la sesión y redirige a `/login` (se excluyen `/api/auth/login` y `/api/auth/me`, donde el 401 es un resultado normal).
- Guards (`core/auth/auth.guards.ts`): `authGuard` (sesión + cambio de contraseña obligatorio), `sessionGuard`, `guestGuard` y `permissionGuard('modulo:accion')`. **Solo mejoran la experiencia; la autorización real es del backend.**

Ejemplo para una ruta futura:

```ts
{ path: 'clinica', canActivate: [authGuard, permissionGuard('clinic:read')], loadComponent: ... }
```

## Estructura (por funcionalidad)
```
src/app/
  core/       servicios transversales: auth (sesión, interceptor, guards), branding
  shared/     utilidades y componentes reutilizables sin lógica de negocio
  features/
    auth/     login y cambio de contraseña
    shell/    layout (encabezado, menú de usuario), panel inicial, 403 y 404
```

## Convenciones
- Componentes standalone, `ChangeDetectionStrategy.OnPush`, estado con signals, rutas con `loadComponent`.
- Textos de interfaz en español; sin textos legales ni datos del consultorio escritos en el código: el nombre del consultorio viene de `GET /api/public/branding`.
- Tokens de marca (negro, dorado, blanco) como variables CSS en `src/styles.scss`; el dorado se usa como acento, el texto pequeño sobre fondo claro usa `--sn-gold-dark`. El logo oficial aún no está en el repositorio: la marca se muestra como texto.
- Accesibilidad: etiquetas asociadas, foco visible, mensajes de error con `role="alert"`, áreas táctiles de 44 px, diseño válido desde 360 px.
- Pruebas: dobles con `HttpTestingController`; datos ficticios (`core/auth/testing.ts`).
- Los errores del backend llegan como `ProblemDetail`; se muestra `detail` cuando existe.
