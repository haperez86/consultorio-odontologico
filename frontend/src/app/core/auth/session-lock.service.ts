import { DestroyRef, Injectable, effect, inject, signal, untracked } from '@angular/core';
import { Router } from '@angular/router';
import { Subject, Subscription } from 'rxjs';
import { AuthenticatedUser } from './auth.models';
import { LOCK_KEY, readMark, writeMark } from './browser-store';
import { SessionService } from './session.service';
import { UserActivity } from './user-activity.service';

export type LockReason = 'inactividad' | 'expirada' | 'manual';

function readReason(): LockReason | null {
  const value = readMark(LOCK_KEY);
  return value === 'inactividad' || value === 'expirada' || value === 'manual' ? value : null;
}

/**
 * Cierre de la sesión en el navegador, igual para inactividad, 401 y «Cerrar sesión»: retira la interfaz completa,
 * descarta las consultas en curso y exige iniciar sesión de nuevo. Mientras `covered` es verdadero, `App` no monta
 * ninguna pantalla. No sustituye la autorización del backend.
 */
@Injectable({ providedIn: 'root' })
export class SessionLock {
  private readonly session = inject(SessionService);
  private readonly activity = inject(UserActivity);
  private readonly router = inject(Router);

  private readonly _covered = signal(false);
  private readonly _reason = signal<LockReason | null>(readReason());
  private readonly _ended = new Subject<void>();
  private watching?: Subscription;
  private returnTo: { userId: AuthenticatedUser['id']; url: string } | null = null;

  readonly covered = this._covered.asReadonly();
  /** Por qué se cerró la última sesión, para explicarlo en el inicio de sesión. */
  readonly reason = this._reason.asReadonly();
  /** La sesión terminó: quien guarde datos en memoria debe soltarlos. */
  readonly ended$ = this._ended.asObservable();

  constructor() {
    effect(() => {
      const user = this.session.user();
      const initialized = this.session.initialized();
      untracked(() => {
        if (user) {
          this.watch();
          return;
        }
        this.unwatch();
        if (initialized) {
          this.activity.forget(); // sin sesión, la hora guardada es de una anterior: no debe bloquear la próxima
        }
      });
    });
    // Otra pestaña cerró la sesión, que es la misma. Una página congelada no recibe `storage`: se revisa al volver.
    const follow = () => {
      const reason = readReason();
      if (reason && this.watching) {
        this.end(reason);
      }
    };
    const signals = ['storage', 'pageshow', 'visibilitychange'];
    signals.forEach((type) => window.addEventListener(type, follow, true));
    inject(DestroyRef).onDestroy(() => {
      signals.forEach((type) => window.removeEventListener(type, follow, true));
      this.unwatch();
    });
  }

  /** El servidor respondió 401: la sesión ya no existe allí. */
  expire(): void {
    this.end('expirada');
  }

  logout(): void {
    this.end('manual', true);
  }

  /** Al abrir o recargar: no se recupera una sesión cerrada ni una que superó el plazo sin uso. */
  mustAuthenticate(): boolean {
    if (!readReason() && this.activity.expiredBefore()) {
      this.remember('inactividad');
      this.session.logout().subscribe();
    }
    return readReason() !== null;
  }

  /** El inicio de sesión ya está en pantalla. */
  uncover(): void {
    this._covered.set(false);
  }

  /** Dónde estaba el usuario al cerrarse la sesión. Solo se ofrece a la misma persona. */
  takeReturnUrl(user: AuthenticatedUser): string | null {
    const target = this.returnTo;
    this.returnTo = null;
    return target?.userId === user.id ? target.url : null;
  }

  private watch(): void {
    if (this.watching) {
      return;
    }
    if (this._reason() || readReason()) {
      writeMark(LOCK_KEY, null);
      this._reason.set(null);
      this.activity.mark();
    }
    this.watching = this.activity.changes$.subscribe((state) => {
      if (state === 'inactivo') {
        this.end('inactividad', true);
      }
    });
  }

  private unwatch(): void {
    this.watching?.unsubscribe();
    this.watching = undefined;
  }

  private remember(reason: LockReason): void {
    this._reason.set(reason);
    writeMark(LOCK_KEY, reason);
    this.activity.forget();
  }

  private end(reason: LockReason, closeRemote = false): void {
    const user = this.session.user();
    if (!user && this._reason()) {
      return; // varios 401 seguidos: el primero ya cerró la sesión
    }
    this.unwatch();
    this.remember(reason);
    if (user) {
      this.returnTo = reason === 'manual' ? null : { userId: user.id, url: this.router.url };
      this._covered.set(true);
    }
    this.session.clear();
    this._ended.next();
    if (closeRemote) {
      // Sin esto, el servidor seguiría aceptando la sesión y bastaría recargar para volver a entrar.
      this.session.logout().subscribe();
    }
    void this.router.navigate(['/login']);
  }
}
