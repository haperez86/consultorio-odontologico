import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, throwError } from 'rxjs';
import { SessionService } from './session.service';

/** Endpoints donde un 401 es un resultado esperado y lo gestiona quien llama. */
const UNAUTHORIZED_EXPECTED = ['/api/auth/login', '/api/auth/me'];

/**
 * Envía cookies en las llamadas a /api y, ante un 401 inesperado (sesión
 * vencida), limpia la sesión local y redirige a /login.
 */
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const session = inject(SessionService);
  const router = inject(Router);
  const isApi = req.url.startsWith('/api/');
  const request = isApi ? req.clone({ withCredentials: true }) : req;

  return next(request).pipe(
    catchError((error: unknown) => {
      if (
        isApi &&
        error instanceof HttpErrorResponse &&
        error.status === 401 &&
        !UNAUTHORIZED_EXPECTED.some((path) => req.url.startsWith(path))
      ) {
        session.clear();
        void router.navigate(['/login']);
      }
      return throwError(() => error);
    }),
  );
};
