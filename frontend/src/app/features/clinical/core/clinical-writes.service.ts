import { DestroyRef, Injectable, inject, signal, computed } from '@angular/core';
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
  /** The unconfirmed write this one sends again. */
  readonly supersedes?: ClinicalWrite;
  readonly patientId: string;
  /** `agenda` for a new appointment, which is not part of the clinical record. */
  readonly section: ClinicalSection | 'agenda';
  /** Form that sent it and that can take it back. */
  readonly form: 'finding' | 'diagnosis' | 'plan' | 'encounter' | 'allergies' | 'medications' | 'anamnesis' | 'appointment';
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
  /** What a saved write created, to open it. */
  readonly recordId?: string;
  /** Unknown result: what asking the server about it answered. `cancelled` waits for the user to read it. */
  readonly checked?: 'pending' | 'cancelled' | 'failed';
  /** How the saved record stands now, when that is not simply «just created». */
  readonly recordStatus?: string;
}

/** The attempts a write sends again, newest first. */
export function repeated(write: ClinicalWrite): ClinicalWrite[] {
  return write.supersedes ? [write.supersedes, ...repeated(write.supersedes)] : [];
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

  /** An unconfirmed resend speaks for the attempts it repeats: they are kept, out of sight, until it is settled. */
  readonly notices = computed(() => {
    const all = this._notices();
    const covered = new Set(all.filter((n) => n.state === 'uncertain').flatMap((n) => repeated(n.write)));
    return covered.size === 0 ? all : all.filter((n) => !covered.has(n.write));
  });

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
          next: (value) => answered(() => this.reportSaved(write, value), () => out.next(value)),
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

  /** A success nobody on screen is going to show. */
  reportSaved(write: ClinicalWrite, result: unknown): void {
    const record = result as { id?: string; status?: string } | null;
    // A replayed answer can bring an appointment cancelled since: that is never announced as saved.
    if (write.form === 'appointment' && record?.status === 'CANCELADA') {
      this.reportCancelled(write, record.id!);
      return;
    }
    this.settle(write, 'saved', '', record?.id, record?.status);
  }

  /** It was created and cancelled afterwards: not a success, and only the user can put it behind. */
  reportCancelled(write: ClinicalWrite, recordId: string): void {
    this.settle(write, 'uncertain', '', recordId);
    this.noteCheck(write, 'cancelled');
  }

  /** A notice the server remembers and this page does not: after reloading or signing in again. */
  recall(notice: WriteNotice, same: (write: ClinicalWrite) => boolean): void {
    if (this.session.isAuthenticated() && ![...this.open].some(same) && !this._notices().some((n) => same(n.write))) {
      this._notices.update((list) => [...list, notice]);
    }
  }

  /** A failure nobody on screen can show. */
  report(write: ClinicalWrite, error: unknown): void {
    this.settle(write, isUncertain(error) ? 'uncertain' : 'failed', clinicalError(error, 'Inténtalo de nuevo.'));
  }

  private settle(write: ClinicalWrite, state: WriteNotice['state'], reason = '', recordId?: string, recordStatus?: string): void {
    if (!this.session.isAuthenticated()) {
      return; // the lock comes first: nothing is kept to be shown later
    }
    const notice: WriteNotice = { write, state, reason, recordId, recordStatus };
    if (state !== 'saved' && this._notices().some((n) => n.write === write && n.state === 'saved')) {
      return; // the server showed it saved: a late answer to the same request does not undo that
    }
    const done = state === 'saved' ? repeated(write) : []; // the slot is taken: nothing earlier is left to tell
    this._notices.update((list) => [...list.filter((n) => n.write !== write && !done.includes(n.write)), notice]);
    if (state === 'saved' || state === 'uncertain') {
      this.settled.next(notice);
    }
  }

  /**
   * Writes of this patient that were, or may have been, applied after leaving their form: what is on screen may be out of
   * date. Call it from an injection context.
   */
  settledLate(patientId: () => string): Observable<WriteNotice> {
    return this.settled.pipe(takeUntilDestroyed(), filter(({ write }) => write.form !== 'appointment' && write.patientId === patientId()));
  }

  /** Closing a notice says nothing about an appointment of unknown result: only the server settles that one. */
  dismiss(notice: WriteNotice): void {
    if (notice.write.form === 'appointment' && notice.state === 'uncertain') {
      return;
    }
    this.resolve(notice.write);
  }

  noteCheck(write: ClinicalWrite, checked: NonNullable<WriteNotice['checked']>): void {
    this._notices.update((list) => list.map((n) => (n.write === write && n.state === 'uncertain' ? { ...n, checked } : n)));
  }

  /** The result is known: nothing is left to tell. */
  resolve(write: ClinicalWrite): void {
    this._notices.update((list) => {
      // Closing a refusal says nothing about the attempts it repeated.
      const refused = list.some((n) => n.write === write && n.state === 'failed');
      const done = refused ? [write] : [write, ...repeated(write)];
      return list.filter((n) => !done.includes(n.write));
    });
  }

  /** Goes back to the original record, only at the user's request. The notice stays until its form has taken it. */
  async reopen(notice: WriteNotice): Promise<void> {
    const { patientId, section } = notice.write;
    const target =
      section === 'agenda'
        ? this.router.createUrlTree(['/agenda', 'nueva'], { queryParams: { patientId } })
        : this.router.createUrlTree(['/pacientes', patientId, 'historia'], {
            queryParams: { seccion: section === 'resumen' ? null : section },
          });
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
