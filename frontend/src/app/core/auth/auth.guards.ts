import { inject } from '@angular/core';
import { CanActivateFn, Router, UrlTree } from '@angular/router';
import { Observable, map, of } from 'rxjs';
import { SessionLock } from './session-lock.service';
import { SessionService } from './session.service';

/** Garantiza que la sesión se haya consultado una vez antes de decidir. Una sesión bloqueada no se consulta. */
function ensureSession(session: SessionService, lock = inject(SessionLock)): Observable<boolean> {
  if (session.initialized()) {
    return of(session.isAuthenticated());
  }
  if (lock.mustAuthenticate()) {
    session.clear();
    return of(false);
  }
  return session.me().pipe(map((user) => user !== null));
}

/**
 * Requiere sesión iniciada y, si el usuario debe cambiar su contraseña,
 * lo envía a esa pantalla. Solo mejora la experiencia: la seguridad es del backend.
 */
export const authGuard: CanActivateFn = (_route, state) => {
  const session = inject(SessionService);
  const router = inject(Router);
  return ensureSession(session).pipe(
    map((authenticated): boolean | UrlTree => {
      if (!authenticated) {
        return router.createUrlTree(['/login'], { queryParams: { returnUrl: state.url } });
      }
      return session.mustChangePassword() ? router.createUrlTree(['/cambiar-contrasena']) : true;
    }),
  );
};

/** Requiere sesión iniciada, sin exigir que la contraseña ya esté cambiada. */
export const sessionGuard: CanActivateFn = () => {
  const session = inject(SessionService);
  const router = inject(Router);
  return ensureSession(session).pipe(
    map((authenticated) => (authenticated ? true : router.createUrlTree(['/login']))),
  );
};

/** Pantallas para visitantes (login): si ya hay sesión, va al panel. */
export const guestGuard: CanActivateFn = () => {
  const session = inject(SessionService);
  const router = inject(Router);
  return ensureSession(session).pipe(
    map((authenticated) => (authenticated ? router.createUrlTree(['/']) : true)),
  );
};

/** Requiere al menos uno de los permisos indicados (`modulo:accion`). */
export function permissionGuard(...required: string[]): CanActivateFn {
  return () => {
    const session = inject(SessionService);
    const router = inject(Router);
    return ensureSession(session).pipe(
      map((authenticated): boolean | UrlTree => {
        if (!authenticated) {
          return router.createUrlTree(['/login']);
        }
        return required.some((p) => session.hasPermission(p))
          ? true
          : router.createUrlTree(['/sin-acceso']);
      }),
    );
  };
}
