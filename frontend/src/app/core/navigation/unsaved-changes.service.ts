import { Injectable, computed, inject, signal } from '@angular/core';
import { CanDeactivateFn } from '@angular/router';
import { SessionService } from '../auth/session.service';

/**
 * Pregunta antes de perder lo escrito en un formulario. El formulario coloca `<sn-unsaved-changes>` y su ruta usa
 * `unsavedChangesGuard`: así Cancelar, Atrás y el menú pasan por el mismo aviso. Una pantalla puede vigilar varios
 * formularios; el aviso lo muestra el que tiene los cambios.
 * Sin sesión nunca retiene: el bloqueo por inactividad o por 401 tiene prioridad sobre los datos sin guardar.
 */
@Injectable({ providedIn: 'root' })
export class UnsavedChanges {
  private readonly session = inject(SessionService);
  private readonly watched = new Set<() => boolean>();
  private readonly _asking = signal<(() => boolean) | null>(null);
  private answer: ((leave: boolean) => void) | null = null;

  /** Hay una salida en espera de respuesta. */
  readonly asking = computed(() => this._asking() !== null);

  /** La salida en espera se pregunta por este formulario. */
  askingFor(changed: () => boolean): boolean {
    return this._asking() === changed;
  }

  /** Vigila un formulario hasta que se llame a la función devuelta. */
  watch(changed: () => boolean): () => void {
    this.watched.add(changed);
    return () => {
      this.watched.delete(changed);
      if (this._asking() === changed) {
        this.reply(false);
      }
    };
  }

  pending(): boolean {
    return this.first() !== null;
  }

  private first(): (() => boolean) | null {
    return this.session.isAuthenticated() ? ([...this.watched].find((changed) => changed()) ?? null) : null;
  }

  canLeave(): true | Promise<boolean> {
    this.answer?.(false); // otra salida reemplaza a la anterior: sigue habiendo un solo aviso
    this.answer = null;
    const first = this.first();
    this._asking.set(first);
    return first === null || new Promise((resolve) => (this.answer = resolve));
  }

  /** Para cambios que no pasan por el enrutador (secciones, volver a una lista): actúa solo si se puede salir. */
  whenCanLeave(action: () => void): void {
    this.whenCanClose(() => {
      this.watched.clear(); // ya se aceptó perderlos: si la acción navega, la guarda no vuelve a preguntar
      action();
    }, action);
  }

  /**
   * Para cerrar un formulario sin dejar la pantalla, que sigue vigilada. `discard` solo se llama si se preguntó y el
   * usuario aceptó perder los cambios; si no había ninguno, `close`.
   */
  whenCanClose(discard: () => void, close = discard): void {
    const leave = this.canLeave();
    if (leave === true) {
      close();
    } else {
      void leave.then((ok) => ok && discard());
    }
  }

  reply(leave: boolean): void {
    const answer = this.answer;
    this.answer = null;
    this._asking.set(null);
    answer?.(leave);
  }
}

export const unsavedChangesGuard: CanDeactivateFn<unknown> = () => inject(UnsavedChanges).canLeave();
