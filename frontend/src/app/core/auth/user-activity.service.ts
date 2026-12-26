import { Injectable, InjectionToken, inject } from '@angular/core';
import { Observable, share } from 'rxjs';
import { LAST_ACTIVITY_KEY, readMark, writeMark } from './browser-store';

/** Tiempo máximo sin interacción real. */
export const IDLE_MS = 5 * 60_000;

/** Interacción real. Mover el ratón, enfocar la ventana o volver a la pestaña no cuentan. */
const ACTIVITY_EVENTS = ['click', 'touchend', 'wheel', 'keydown'] as const;
/** Momentos en que los temporizadores pudieron quedar detenidos: se comprueba el plazo sin contarlos como uso. */
const CHECK_EVENTS = ['visibilitychange', 'pageshow'] as const;
/** La rueda y el teclado disparan muchos eventos: basta guardar la hora una vez por segundo. */
const WRITE_GAP_MS = 1_000;

/** Descarta los eventos creados por código. Las pruebas lo sustituyen: no pueden generar eventos del usuario. */
export const IS_USER_EVENT = new InjectionToken<(e: Event) => boolean>('IS_USER_EVENT', {
  providedIn: 'root',
  factory: () => (e) => e.isTrusted,
});

/**
 * Único detector de inactividad de la aplicación. Solo escucha mientras alguien lo observa. La hora de la última
 * interacción se comparte entre pestañas, para que una olvidada no dé por inactiva a la que está en uso.
 */
@Injectable({ providedIn: 'root' })
export class UserActivity {
  private readonly isUserEvent = inject(IS_USER_EVENT);
  private last = 0;
  private written = 0;
  private idle = false;

  /** `activo` en cada interacción; `inactivo` una sola vez al cumplirse el plazo. */
  readonly changes$ = new Observable<'activo' | 'inactivo'>((observer) => {
    let timer: ReturnType<typeof setTimeout> | undefined;
    const check = () => {
      clearTimeout(timer);
      if (this.idle) {
        return;
      }
      const left = IDLE_MS - this.elapsed();
      if (left > 0) {
        timer = setTimeout(check, left);
      } else {
        this.idle = true;
        observer.next('inactivo');
      }
    };
    const onActivity = (e: Event) => {
      if (!this.isReal(e)) {
        return;
      }
      if (!this.idle && this.isIdle()) {
        check(); // el plazo ya venció con el equipo suspendido: esta interacción llega tarde
        return;
      }
      this.idle = false;
      this.mark();
      check();
      observer.next('activo');
    };
    this.idle = false;
    if (!this.lastSeen()) {
      this.mark();
    }
    ACTIVITY_EVENTS.forEach((type) => document.addEventListener(type, onActivity, { passive: true }));
    CHECK_EVENTS.forEach((type) => window.addEventListener(type, check, true));
    check();
    return () => {
      clearTimeout(timer);
      ACTIVITY_EVENTS.forEach((type) => document.removeEventListener(type, onActivity));
      CHECK_EVENTS.forEach((type) => window.removeEventListener(type, check, true));
    };
  }).pipe(share());

  /** Time left before the idle limit; zero or less once it has passed. */
  remaining(): number {
    return IDLE_MS - this.elapsed();
  }

  isIdle(): boolean {
    return this.elapsed() >= IDLE_MS;
  }

  /** La última interacción registrada, en esta visita o en una anterior, superó el plazo. */
  expiredBefore(): boolean {
    return this.lastSeen() > 0 && this.isIdle();
  }

  mark(): void {
    this.last = Date.now();
    if (Math.abs(this.last - this.written) >= WRITE_GAP_MS) {
      this.written = this.last;
      writeMark(LAST_ACTIVITY_KEY, String(this.last));
    }
  }

  forget(): void {
    this.last = 0;
    this.written = 0;
    writeMark(LAST_ACTIVITY_KEY, null);
  }

  private lastSeen(): number {
    return Math.max(this.last, Number(readMark(LAST_ACTIVITY_KEY)) || 0);
  }

  private elapsed(): number {
    const ms = Date.now() - this.lastSeen();
    if (ms < 0) {
      this.last = 0;
      this.written = 0;
      this.mark(); // el reloj del equipo se atrasó: se cuenta desde ahora
      return 0;
    }
    return ms;
  }

  private isReal(e: Event): boolean {
    // Una tecla atascada se repite sola, y las de cambio de pestaña o ventana no son uso de la aplicación.
    const ignored = e instanceof KeyboardEvent && (e.repeat || ['Control', 'Alt', 'Shift', 'Meta'].includes(e.key));
    return !ignored && this.isUserEvent(e);
  }
}
