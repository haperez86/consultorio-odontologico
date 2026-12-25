import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';
import { MonoTypeOperatorFunction, Observable, Subject, TimeoutError, filter } from 'rxjs';
import { SessionLock } from '../../../core/auth/session-lock.service';
import { SessionService } from '../../../core/auth/session.service';
import { clinicalError, isUncertain } from './clinical-errors';
import type { ClinicalSection } from './clinical-record.page';

/** After this long without an answer the result is reported as unconfirmed. The request is neither cancelled nor repeated. */
export const WRITE_TIMEOUT_MS = 60_000;

/** A write exactly as it was sent. It is built once, when saving starts, and never read again from the screen. */
export interface ClinicalWrite<C = unknown> {
  readonly patientId: string;
  readonly section: ClinicalSection;
  /** Form that sent it and that can take it back. */
  readonly form: 'finding' | 'diagnosis' | 'plan' | 'encounter' | 'allergies' | 'medications' | 'anamnesis';
  /** What was sent, to name it in a notice (kind of operation, tooth, surface). Never what the user typed. */
  readonly what: string;
  /** Record it belongs to and what was typed, for its own form. In memory only. */
  readonly context: C;
  /** False when it was a single action, with no text to give back. */
  readonly typed?: boolean;
}

export interface WriteNotice {
  readonly write: ClinicalWrite;
  readonly state: 'saving' | 'saved' | 'failed' | 'uncertain';
  /** Why it failed, for the form it came from. */
  readonly reason: string;
}

/**
 * Follows every clinical write until its result is known. While its form is on screen the answer goes to the form; once
 * the user has left, it becomes a notice (`<sn-clinical-notices>`) that keeps the identity of the original record.
 * Everything lives in memory and is dropped when the session ends.
 */
@Injectable({ providedIn: 'root' })
export class ClinicalWrites {
  private readonly session = inject(SessionService);
  private readonly router = inject(Router);
  /** Sent and not answered. */
  private readonly open = new Set<ClinicalWrite>();
  /** Their form is gone, or was already told that the result is unknown. */
  private readonly detached = new Set<ClinicalWrite>();
  private readonly settled = new Subject<WriteNotice>();
  private readonly _notices = signal<readonly WriteNotice[]>([]);
  private readonly _resume = signal<WriteNotice | null>(null);

  readonly notices = this._notices.asReadonly();

  constructor() {
    inject(SessionLock)
      .ended$.pipe(takeUntilDestroyed())
      .subscribe(() => {
        this.open.clear();
        this.detached.clear();
        this._notices.set([]);
        this._resume.set(null);
      });
  }

  /** Like `whileOpen`, but an answer that arrives after leaving is reported instead of ignored. */
  track<T>(write: ClinicalWrite, destroyRef: DestroyRef): MonoTypeOperatorFunction<T> {
    return (source) =>
      new Observable<T>((out) => {
        this.open.add(write);
        const stopWatching = destroyRef.onDestroy(() => this.detach(write));
        const timer = setTimeout(() => {
          stopWatching();
          const error = new TimeoutError();
          if (this.detached.has(write)) {
            this.report(write, error);
          } else {
            this.detached.add(write);
            out.error(error);
          }
        }, WRITE_TIMEOUT_MS);
        const answered = (late: () => void, onTime: () => void) => {
          clearTimeout(timer);
          stopWatching();
          this.open.delete(write);
          if (this.detached.delete(write)) {
            late();
          } else if (!destroyRef.destroyed) {
            onTime();
          }
        };
        source.subscribe({
          next: (value) => answered(() => this.settle(write, 'saved'), () => out.next(value)),
          error: (error: unknown) => answered(() => this.report(write, error), () => out.error(error)),
          complete: () => answered(() => undefined, () => out.complete()),
        });
      });
  }

  /** The form that sent it is closed: the write goes on and its result will be a notice. */
  detach(write: ClinicalWrite | null): void {
    if (write && this.open.has(write) && !this.detached.has(write)) {
      this.detached.add(write);
      this.settle(write, 'saving');
    }
  }

  /** A failure nobody on screen can show. */
  report(write: ClinicalWrite, error: unknown): void {
    this.settle(write, isUncertain(error) ? 'uncertain' : 'failed', clinicalError(error, 'Inténtalo de nuevo.'));
  }

  private settle(write: ClinicalWrite, state: WriteNotice['state'], reason = ''): void {
    if (!this.session.isAuthenticated()) {
      return; // the lock comes first: nothing is kept to be shown later
    }
    const notice: WriteNotice = { write, state, reason };
    this._notices.update((list) => [...list.filter((n) => n.write !== write), notice]);
    if (state === 'saved' || state === 'uncertain') {
      this.settled.next(notice);
    }
  }

  /**
   * Writes of this patient that were, or may have been, applied after leaving their form: what is on screen may be out of
   * date. Call it from an injection context.
   */
  settledLate(patientId: () => string): Observable<WriteNotice> {
    return this.settled.pipe(takeUntilDestroyed(), filter(({ write }) => write.patientId === patientId()));
  }

  dismiss(notice: WriteNotice): void {
    this._notices.update((list) => list.filter((n) => n.write !== notice.write));
  }

  /** Goes back to the original record, only at the user's request. The notice stays until its form has taken it. */
  async reopen(notice: WriteNotice): Promise<void> {
    const { patientId, section } = notice.write;
    const queryParams = { seccion: section === 'resumen' ? null : section };
    const target = this.router.createUrlTree(['/pacientes', patientId, 'historia'], { queryParams });
    // Already there: the router would ignore it and answer false, as if it had been refused.
    const arrived = this.router.serializeUrl(target) === this.router.url || (await this.router.navigateByUrl(target));
    if (arrived && this._notices().includes(notice)) {
      this._resume.set(notice);
    }
  }

  /** The notice this form must take back, if any. Read it in an effect; each one is handed over once. */
  takeResume(form: ClinicalWrite['form'], patientId: string): WriteNotice | null {
    const notice = this._resume();
    if (notice?.write.form !== form || notice.write.patientId !== patientId) {
      return null;
    }
    this._resume.set(null);
    return notice;
  }
}
