import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, takeUntil, throwError } from 'rxjs';
import { SessionLock } from './session-lock.service';

/** Endpoints donde un 401 es un resultado esperado, o no habla de la sesión del usuario, y lo gestiona quien llama. */
const UNAUTHORIZED_EXPECTED = ['/api/auth/login', '/api/auth/me', '/api/public/'];
/** No traen datos de pacientes y deben terminar aunque la sesión se cierre: son parte de cerrarla y volver a entrar. */
const OUTLIVES_SESSION = ['/api/auth/', '/api/public/'];

/**
 * Envía cookies en las llamadas a /api y, ante un 401 inesperado (sesión
 * vencida), cierra la sesión local y redirige a /login. Al cerrarse la sesión por
 * cualquier motivo cancela lo que siga en curso: una respuesta tardía no vuelve a mostrar datos.
 */
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const lock = inject(SessionLock);
  const isApi = req.url.startsWith('/api/');
  const request = isApi ? req.clone({ withCredentials: true }) : req;

  const response = next(request);
  const guarded = isApi && !OUTLIVES_SESSION.some((path) => req.url.startsWith(path));

  return (guarded ? response.pipe(takeUntil(lock.ended$)) : response).pipe(
    catchError((error: unknown) => {
      if (
        isApi &&
        error instanceof HttpErrorResponse &&
        error.status === 401 &&
        !UNAUTHORIZED_EXPECTED.some((path) => req.url.startsWith(path))
      ) {
        lock.expire();
      }
      return throwError(() => error);
    }),
  );
};
