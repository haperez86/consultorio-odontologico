import { Injectable, inject, signal } from '@angular/core';
import { Observable, timeout } from 'rxjs';
import { ClinicalWrite, ClinicalWrites, WriteNotice, repeated } from '../clinical/core/clinical-writes.service';
import { AgendaApi } from './agenda-api.service';
import { AppointmentOperation } from './agenda.models';

/** A request that never answers would leave the notice and its patient with nothing to press. */
export const OPERATION_TIMEOUT_MS = 20_000;

/** A new appointment as it was sent. */
export interface AppointmentAttempt {
  /** What the form held; null after reloading, because it only ever lived in memory. */
  readonly form: (Record<string, unknown> & { date: string; time: string }) | null;
  /** Identifies the operation on the server. */
  readonly key: string;
  readonly startsAt: string;
}

export type CheckActivity = 'checking' | 'resending' | 'discarding';

const attemptOf = (write: ClinicalWrite) => write.context as AppointmentAttempt;

/**
 * Settles appointments whose result is unknown by asking the server about their key: it either created one appointment,
 * has not yet, or never will. Nothing is inferred from what the agenda shows.
 */
@Injectable({ providedIn: 'root' })
export class AppointmentCheck {
  private readonly api = inject(AgendaApi);
  private readonly writes = inject(ClinicalWrites);
  private readonly active = signal<ReadonlyMap<ClinicalWrite, CheckActivity>>(new Map());

  /** What is being done about this unconfirmed appointment; nothing else may start meanwhile. */
  activity(write: ClinicalWrite): CheckActivity | undefined {
    return this.active().get(write);
  }

  /** The form is sending it again. */
  hold(write: ClinicalWrite): void {
    this.mark(write, 'resending');
  }

  release(write: ClinicalWrite): void {
    this.mark(write, undefined);
  }

  check(write: ClinicalWrite): void {
    this.ask(write, 'checking', this.api.operation(attemptOf(write).key));
  }

  /** The user gives the attempt up. It only goes away once the server guarantees it can never be saved. */
  discard(write: ClinicalWrite): void {
    this.ask(write, 'discarding', this.api.abandonOperation(attemptOf(write).key));
  }

  /** The server refused this send, so nothing was saved: close its key, and with it the attempts it repeated. */
  drop(write: ClinicalWrite): void {
    this.api.abandonOperation(attemptOf(write).key).subscribe({
      next: (operation) => {
        if (operation.state === 'COMPLETED') {
          this.settle(write, operation);
        } else {
          repeated(write).forEach((earlier) => this.writes.resolve(earlier));
        }
      },
      // Left pending: the server will not allow another send for this patient, and recovery lists it.
      error: () => undefined,
    });
  }

  /** Abandons a key that never sent anything. */
  forget(key: string): void {
    this.api.abandonOperation(key).subscribe({ error: () => undefined });
  }

  /** The user has seen the result: it does not come back after reloading. */
  seen(write: ClinicalWrite): void {
    this.api.acknowledgeOperation(attemptOf(write).key).subscribe({ error: () => undefined });
  }

  acknowledgeCancelled(write: ClinicalWrite): void {
    this.seen(write);
    this.writes.resolve(write);
  }

  /** Brings back what this user left unsettled, from any session or device. No patient data travels in the notice. */
  recover(): void {
    this.api.openOperations().subscribe({
      next: (list) =>
        list.forEach((operation) => {
          const context: AppointmentAttempt = { form: null, key: operation.key, startsAt: operation.startsAt };
          const write: ClinicalWrite = { patientId: operation.patientId, section: 'agenda', form: 'appointment', what: 'una cita', context };
          const cancelled = operation.appointmentStatus === 'CANCELADA';
          this.writes.recall(
            {
              write,
              state: operation.state === 'COMPLETED' && !cancelled ? 'saved' : 'uncertain',
              reason: '',
              recordId: operation.appointmentId ?? undefined,
              recordStatus: operation.appointmentStatus ?? undefined,
              checked: cancelled ? 'cancelled' : operation.state === 'PENDING' ? 'pending' : undefined,
            },
            (other) => other.form === 'appointment' && attemptOf(other).key === operation.key,
          );
        }),
      error: () => undefined, // the server still refuses a second send for that patient
    });
  }

  /** The notice still waiting for an answer about this patient, if any. */
  unresolved(patientId: string | undefined): WriteNotice | undefined {
    return this.writes
      .notices()
      .find((n) => n.state === 'uncertain' && n.write.form === 'appointment' && n.write.patientId === patientId);
  }

  private ask(write: ClinicalWrite, activity: CheckActivity, request: Observable<AppointmentOperation>): void {
    if (this.activity(write)) {
      return;
    }
    this.mark(write, activity);
    request.pipe(timeout(OPERATION_TIMEOUT_MS)).subscribe({
      next: (operation) => this.settle(write, operation),
      error: () => {
        this.release(write);
        this.writes.noteCheck(write, 'failed');
      },
      // Also reached when the session ends and the read is dropped.
      complete: () => this.release(write),
    });
  }

  private settle(write: ClinicalWrite, operation: AppointmentOperation): void {
    // Settled by other means while this was on its way: a late answer must not bring it back.
    if (this.writes.notices().some((n) => n.write === write && n.state === 'saved')) {
      return;
    }
    switch (operation.state) {
      case 'ABANDONED':
        this.writes.resolve(write);
        break;
      case 'PENDING':
        this.writes.noteCheck(write, 'pending');
        break;
      case 'COMPLETED':
        this.writes.reportSaved(write, { id: operation.appointmentId, status: operation.appointmentStatus });
    }
  }

  private mark(write: ClinicalWrite, activity: CheckActivity | undefined): void {
    this.active.update((map) => {
      const next = new Map(map);
      if (activity) {
        next.set(write, activity);
      } else {
        next.delete(write);
      }
      return next;
    });
  }
}

/** Sending exactly the same again is always safe; it only needs what was typed, and a result still open. */
export function mayResend({ write, checked }: WriteNotice): boolean {
  return attemptOf(write).form !== null && checked !== 'cancelled';
}
