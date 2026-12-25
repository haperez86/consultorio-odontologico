import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { Observable, catchError, finalize, map, of, shareReplay, switchMap, tap, timeout } from 'rxjs';
import { AuthenticatedUser, ChangePasswordRequest, LoginRequest } from './auth.models';

/** Si el servidor no contesta al cierre, no se impide volver a entrar. */
const LOGOUT_TIMEOUT_MS = 8_000;

/**
 * Estado de sesión en memoria. La sesión real vive en una cookie HttpOnly
 * gestionada por el backend; aquí no se guarda nada en localStorage/sessionStorage.
 */
@Injectable({ providedIn: 'root' })
export class SessionService {
  private readonly http = inject(HttpClient);

  private readonly _user = signal<AuthenticatedUser | null>(null);
  private readonly _initialized = signal(false);
  private closing: Observable<void> | null = null;

  readonly user = this._user.asReadonly();
  /** true cuando ya se consultó /api/auth/me al menos una vez. */
  readonly initialized = this._initialized.asReadonly();
  readonly isAuthenticated = computed(() => this._user() !== null);
  readonly mustChangePassword = computed(() => this._user()?.mustChangePassword === true);

  /** Espera a un cierre en curso: su respuesta borra la cookie y anularía la sesión recién iniciada. */
  login(request: LoginRequest): Observable<AuthenticatedUser> {
    return (this.closing ?? of(undefined)).pipe(
      switchMap(() => this.http.post<AuthenticatedUser>('/api/auth/login', request)),
      tap((user) => {
        this._user.set(user);
        this._initialized.set(true);
      }),
    );
  }

  /** Cierra sesión en el servidor; la sesión local se limpia siempre. */
  logout(): Observable<void> {
    this.closing = this.http.post<void>('/api/auth/logout', {}).pipe(
      timeout(LOGOUT_TIMEOUT_MS),
      map(() => undefined),
      catchError(() => of(undefined)),
      finalize(() => {
        this.closing = null;
        this.clear();
      }),
      shareReplay(1),
    );
    return this.closing;
  }

  /** Consulta la sesión vigente. Un 401 se interpreta como "sin sesión". */
  me(): Observable<AuthenticatedUser | null> {
    return this.http.get<AuthenticatedUser>('/api/auth/me').pipe(
      tap((user) => this._user.set(user)),
      catchError((error: HttpErrorResponse) => {
        if (error.status === 401) {
          this._user.set(null);
          return of(null);
        }
        throw error;
      }),
      tap(() => this._initialized.set(true)),
    );
  }

  changePassword(request: ChangePasswordRequest): Observable<void> {
    return this.http.post<void>('/api/auth/change-password', request).pipe(
      tap(() => {
        const current = this._user();
        if (current) {
          this._user.set({ ...current, mustChangePassword: false });
        }
      }),
    );
  }

  hasPermission(permission: string): boolean {
    return this._user()?.permissions.includes(permission) ?? false;
  }

  /** Limpia la sesión local (logout, 401). Mantiene `initialized` para no re-consultar. */
  clear(): void {
    this._user.set(null);
    this._initialized.set(true);
  }
}
