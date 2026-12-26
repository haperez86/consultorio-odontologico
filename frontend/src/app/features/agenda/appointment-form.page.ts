import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subscription, catchError, filter, tap, throwError, timeout } from 'rxjs';
import { HttpErrorResponse } from '@angular/common/http';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { NavigationCancel, NavigationCancellationCode, Router, RouterLink } from '@angular/router';
import { SessionService } from '../../core/auth/session.service';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';
import { fullName } from '../../shared/util/format';
import { errorMessage } from '../../shared/util/http-errors';
import { UnsavedChanges } from '../../core/navigation/unsaved-changes.service';
import { UnsavedChangesComponent } from '../../shared/ui/unsaved-changes.component';
import { clinicalError, isUncertain } from '../clinical/core/clinical-errors';
import { ClinicalWrite, ClinicalWrites, WriteNotice } from '../clinical/core/clinical-writes.service';
import { PatientSummary } from '../patients/patient.models';
import { PatientsApi } from '../patients/patients-api.service';
import { ServiceResponse } from '../services/service.models';
import { ServicesApi } from '../services/services-api.service';
import { AgendaApi } from './agenda-api.service';
import { AppointmentAttempt, AppointmentCheck, OPERATION_TIMEOUT_MS, mayResend } from './appointment-check.service';
import { formatTimeRange, todayKey, utcRange, addDays, zonedToUtcIso } from './agenda-dates';
import { AppointmentResponse, appointmentTitle, occupiesSlot } from './agenda.models';
import { AppointmentOrigin } from './appointment-origin.service';
import { ClinicTimezone } from './clinic-timezone.service';
import { HoursWarningComponent } from './hours-warning.component';

/** A refusal, not an unknown result: until the operation is registered nothing is sent. */
const notSent = (error: unknown) =>
  error instanceof HttpErrorResponse && error.status >= 400 && error.status < 500
    ? error
    : new HttpErrorResponse({ status: 424, error: { detail: 'La cita no se envió: no se pudo registrar el envío. Inténtalo de nuevo.' } });

/**
 * Nueva cita (S6). Una columna en móvil con barra de acciones pegajosa. La disponibilidad la decide el
 * backend (409 "franja ocupada"); aquí solo se muestran las franjas ocupadas del día como ayuda.
 */
@Component({
  selector: 'app-appointment-form-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, RouterLink, StateMessageComponent, StickyActionsComponent, UnsavedChangesComponent, HoursWarningComponent],
  templateUrl: './appointment-form.page.html',
})
export class AppointmentFormPage implements OnInit {
  private readonly fb = inject(FormBuilder);
  private readonly router = inject(Router);
  private readonly api = inject(AgendaApi);
  private readonly patientsApi = inject(PatientsApi);
  private readonly servicesApi = inject(ServicesApi);
  private readonly session = inject(SessionService);
  private readonly clinicTz = inject(ClinicTimezone);
  private readonly destroyRef = inject(DestroyRef);
  private readonly unsaved = inject(UnsavedChanges);
  private readonly writes = inject(ClinicalWrites);
  private readonly checks = inject(AppointmentCheck);
  /** Form as it was opened, to tell real changes from what the address brought. */
  private baseline = '';
  private readonly sent = signal<ClinicalWrite | null>(null);
  /** The server saved exactly this, even if its answer arrived too late to move the screen. */
  private readonly savedWrite = signal<ClinicalWrite | null>(null);
  /** An answer that came while leaving, so it may not have been read: it becomes a notice if the screen is closed. */
  private unread: { write: ClinicalWrite; error: unknown } | null = null;
  /** Cancelar vuelve a la pantalla de la que se partió, con su fecha y filtros. */
  protected readonly cancelTo = this.router.parseUrl(inject(AppointmentOrigin).current().url);

  /** Query param opcional ?patientId= (enlazado por la ruta). */
  readonly patientId = input<string | undefined>(undefined);
  /** Preselección desde el calendario: ?fecha=yyyy-MM-dd&hora=HH:mm&duracion=minutos. */
  readonly fecha = input<string | undefined>(undefined);
  readonly hora = input<string | undefined>(undefined);
  readonly duracion = input<string | undefined>(undefined);

  protected readonly tz = this.clinicTz.zone;
  protected readonly canSearchPatients = computed(() => {
    this.session.user();
    return this.session.hasPermission('patient:read');
  });

  protected readonly form = this.fb.group({
    serviceId: this.fb.nonNullable.control(''),
    reason: this.fb.nonNullable.control('', [Validators.maxLength(200)]),
    date: this.fb.nonNullable.control(todayKey(this.clinicTz.zone()), [Validators.required]),
    time: this.fb.nonNullable.control('', [Validators.required]),
    duration: this.fb.control<number | null>(null, [Validators.min(5), Validators.max(480)]),
    adminNotes: this.fb.nonNullable.control('', [Validators.maxLength(500)]),
  });

  protected readonly searchTerm = this.fb.nonNullable.control('');
  protected readonly searchState = signal<'idle' | 'loading' | 'error' | 'done'>('idle');
  protected readonly searchError = signal('');
  protected readonly results = signal<PatientSummary[]>([]);
  protected readonly patient = signal<{ id: string; name: string; fromAddress: boolean } | null>(null);
  protected readonly patientLoading = signal(false);
  protected readonly patientError = signal('');

  protected readonly services = signal<ServiceResponse[]>([]);
  protected readonly servicesFailed = signal(false);
  protected readonly dayBusy = signal<AppointmentResponse[]>([]);

  protected readonly submitted = signal(false);
  /** `registering` the operation, `ready` to send but a leave is being asked about, `sending` once the request is out. */
  protected readonly phase = signal<'idle' | 'registering' | 'ready' | 'sending'>('idle');
  /** Busy with this form in any phase: nothing on it can change. */
  protected readonly saving = computed(() => this.phase() !== 'idle');
  /** Why leaving now means nothing is sent; empty once it was, or when nothing is under way. */
  protected readonly preparing = computed(() => {
    switch (this.phase()) {
      case 'registering':
        return 'Se está registrando el envío y la cita todavía no se ha enviado. Si sales ahora no se enviará y lo escrito se perderá.';
      case 'ready':
        return 'Envío registrado: la cita todavía no se ha enviado. Se enviará si te quedas; si sales, no se enviará y lo escrito se perderá.';
      default:
        return '';
    }
  });
  private registering?: Subscription;
  /** Key registered for a send that has not left; none when repeating an earlier one, whose key must survive. */
  private unsentKey: string | null = null;
  /** The request that has not left yet. */
  private readonly held = signal<(() => void) | null>(null);
  protected readonly conflict = signal<string | null>(null);
  protected readonly formError = signal<string | null>(null);

  private durationAutofilled = false;

  /** An appointment of this patient was sent from a screen already left, and has no answer yet. */
  protected readonly pending = computed(() => {
    const id = this.patient()?.id;
    return this.writes.notices().some((n) => n.state === 'saving' && n.write.form === 'appointment' && n.write.patientId === id);
  });

  /** What is on screen was saved by an answer that came after giving up on it: it must not be sent again. */
  protected readonly savedLate = (): boolean => {
    const write = this.savedWrite();
    return (
      write !== null &&
      write.patientId === this.patient()?.id &&
      JSON.stringify((write.context as AppointmentAttempt).form) === JSON.stringify(this.form.getRawValue())
    );
  };

  /** An earlier appointment of this patient may or may not exist. */
  protected readonly unresolved = computed(() => this.checks.unresolved(this.patient()?.id));

  /** While it is unresolved nothing is sent for this patient, except exactly the same again: same key, one appointment. */
  protected blocked(): boolean {
    const earlier = this.unresolved();
    if (!earlier) {
      return false;
    }
    const sent = (earlier.write.context as AppointmentAttempt).form;
    return !mayResend(earlier) || !!this.checks.activity(earlier.write) || JSON.stringify(sent) !== JSON.stringify(this.form.getRawValue());
  }

  /** A refused attempt asked back while newer typing is on screen: the user chooses which one to keep. */
  protected readonly offered = signal<WriteNotice | null>(null);
  /** What kind of earlier attempt is on screen, to never call an unconfirmed one unsaved. */
  protected readonly restored = signal<WriteNotice['state'] | null>(null);

  /** «Volver a intentarlo», waiting to know which patient is on screen. */
  private readonly resume = signal<WriteNotice | null>(null);
  protected readonly otherPatient = signal(false);

  protected readonly hasChanges = (): boolean =>
    !this.savedLate() &&
    (JSON.stringify(this.form.getRawValue()) !== this.baseline ||
      this.patient()?.fromAddress === false ||
      this.searchTerm.value.trim() !== '');

  constructor() {
    // Sends what was held as soon as no leave is being asked about or under way.
    effect(() => {
      const send = this.held();
      if (!send || this.unsaved.asking() || this.router.currentNavigation()) {
        return;
      }
      untracked(() => {
        this.held.set(null);
        send();
      });
    });
    // «Volver a intentarlo» on the notice of a refused appointment gives back what was typed for that patient.
    effect(() => {
      const patientId = this.patientId();
      const notice = patientId ? this.writes.takeResume('appointment', patientId) : null;
      if (notice) {
        this.resume.set(notice);
      }
    });
    effect(() => {
      const notice = this.resume();
      if (!notice || this.patientLoading() || this.saving()) {
        return;
      }
      const patient = this.patient();
      untracked(() => {
        this.resume.set(null);
        // The address is not enough: «Cambiar paciente» changes who is on screen without changing it.
        if (patient?.id !== notice.write.patientId) {
          this.otherPatient.set(true);
        } else if (this.hasChanges()) {
          this.offered.set(notice); // never over newer typing without asking
        } else {
          this.restore(notice);
        }
      });
    });
    effect(() => {
      const id = this.patient()?.id;
      const found = this.writes.notices().find((n) => n.state === 'saved' && n.write.form === 'appointment' && n.write.patientId === id && (n.write === this.sent() || this.sameAsScreen(n.write)));
      const write = found?.write ?? null;
      const state = found?.state;
      if (state === 'saved') {
        untracked(() => this.savedWrite.set(write)); // a late answer, or the server was asked
      }
    });
    // Staying after the question means the answer is read here, on the form: no notice for it later.
    this.router.events
      .pipe(
        filter((e) => e instanceof NavigationCancel && e.code === NavigationCancellationCode.GuardRejected),
        takeUntilDestroyed(),
      )
      .subscribe(() => (this.unread = null));
    this.destroyRef.onDestroy(() => {
      this.abandon(); // gone without being asked: what had not left never will, and the earlier attempt is free again
      const left = this.unread;
      if (left && !this.writes.notices().some((n) => n.write === left.write)) {
        this.writes.report(left.write, left.error);
      }
    });
  }

  private sameAsScreen(write: ClinicalWrite): boolean {
    return JSON.stringify((write.context as AppointmentAttempt).form) === untracked(() => JSON.stringify(this.form.getRawValue()));
  }

  protected restore(notice: WriteNotice): void {
    if (this.saving() || notice.write.patientId !== this.patient()?.id) {
      return;
    }
    this.form.setValue((notice.write.context as AppointmentAttempt).form as ReturnType<typeof this.form.getRawValue>);
    this.serviceId.set(this.form.controls.serviceId.value);
    if (this.form.controls.date.value !== this.dateValue()) {
      this.onDateChange(this.form.controls.date.value);
    }
    this.writes.dismiss(notice);
    this.offered.set(null);
    this.formError.set(null);
    this.conflict.set(null);
    this.restored.set(notice.state);
  }

  protected keepTyping(): void {
    this.offered.set(null);
  }

  /** The earlier attempt, so it can be compared before replacing anything. */
  protected attemptSummary(notice: WriteNotice): string {
    const v = (notice.write.context as AppointmentAttempt).form as ReturnType<typeof this.form.getRawValue>;
    const what = this.services().find((s) => s.id === v.serviceId)?.name ?? v.reason;
    return `${v.date.split('-').reverse().join('/')} a las ${v.time}${what ? ` · ${what}` : ''}`;
  }

  protected checkAgenda(): void {
    void this.router.navigate(['/agenda']);
  }

  protected leaveMessage(): string {
    const answer = this.formError() ?? this.conflict();
    return `${answer ? answer + ' ' : ''}Hay datos de la nueva cita sin guardar. Si sales o cambias de paciente, se perderán.`;
  }

  protected readonly selectedService = computed(() => {
    const id = this.serviceId();
    return this.services().find((s) => s.id === id) ?? null;
  });
  private readonly serviceId = signal('');
  private readonly dateValue = signal(this.form.controls.date.value);

  /** Appointments this patient already has on the chosen day, so the same one is not booked twice. */
  protected readonly ownThatDay = computed(() => {
    const id = this.patient()?.id;
    return this.dayBusy()
      .filter((a) => a.patient.id === id && occupiesSlot(a.status))
      .map((a) => formatTimeRange(a.startsAt, a.endsAt, this.tz()))
      .join(', ');
  });

  protected readonly busyText = computed(() =>
    this.dayBusy()
      .filter((a) => occupiesSlot(a.status))
      .map((a) => ({ id: a.id, range: formatTimeRange(a.startsAt, a.endsAt, this.tz()), title: appointmentTitle(a) })),
  );

  ngOnInit(): void {
    this.clinicTz.load();
    this.servicesApi.list(true).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (list) => this.services.set(list.filter((s) => s.active)),
      error: () => this.servicesFailed.set(true),
    });
    const f = this.fecha();
    if (f && /^\d{4}-\d{2}-\d{2}$/.test(f)) {
      this.form.controls.date.setValue(f);
    }
    const h = this.hora();
    if (h && /^\d{2}:\d{2}$/.test(h)) {
      this.form.controls.time.setValue(h);
    }
    const dur = Number(this.duracion());
    if (Number.isInteger(dur) && dur >= 5 && dur <= 480) {
      this.form.controls.duration.setValue(dur);
    }
    this.baseline = JSON.stringify(this.form.getRawValue());
    const preset = this.patientId();
    if (preset) {
      this.patientLoading.set(true);
      this.patientsApi.get(preset).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
        next: (p) => {
          this.patientLoading.set(false);
          if (p.status !== 'ACTIVE') {
            this.patientError.set('El paciente está inactivo y no se pueden programar citas.');
            return;
          }
          this.patient.set({ id: p.id, name: fullName(p), fromAddress: true });
        },
        error: (e) => {
          this.patientLoading.set(false);
          this.patientError.set(errorMessage(e, 'No se pudo cargar el paciente.'));
        },
      });
    }
    this.loadBusy();
  }

  protected onServiceChange(id: string): void {
    this.serviceId.set(id);
    const svc = this.services().find((s) => s.id === id);
    const durationCtl = this.form.controls.duration;
    if (svc?.suggestedDurationMinutes && (durationCtl.value === null || this.durationAutofilled)) {
      durationCtl.setValue(svc.suggestedDurationMinutes);
      this.durationAutofilled = true;
    } else if (!svc && this.durationAutofilled) {
      durationCtl.setValue(null);
      this.durationAutofilled = false;
    }
  }

  protected onDurationInput(): void {
    this.durationAutofilled = false;
  }

  protected onDateChange(value: string): void {
    this.dateValue.set(value);
    this.conflict.set(null);
    this.loadBusy();
  }

  private loadBusy(): void {
    const date = this.dateValue();
    if (!date) {
      this.dayBusy.set([]);
      return;
    }
    const range = utcRange(date, addDays(date, 1), this.tz());
    this.api.list(range).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (list) => this.dayBusy.set(list),
      error: () => this.dayBusy.set([]), // ayuda opcional: el backend valida el cruce al guardar
    });
  }

  protected search(): void {
    const q = this.searchTerm.value.trim();
    if (q.length < 2) {
      this.searchError.set('Escribe al menos 2 caracteres para buscar.');
      this.searchState.set('error');
      return;
    }
    this.searchState.set('loading');
    this.patientsApi.list({ q, status: 'ACTIVE', page: 0, size: 10 }).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (page) => {
        this.results.set(page.items.filter((p) => p.status === 'ACTIVE'));
        this.searchState.set('done');
      },
      error: (e) => {
        this.searchError.set(errorMessage(e, 'No se pudo buscar pacientes.'));
        this.searchState.set('error');
      },
    });
  }

  /** What was shown about the previous patient does not describe the next one. */
  private forgetAnswers(): void {
    this.offered.set(null);
    this.restored.set(null);
    this.otherPatient.set(false);
    this.formError.set(null);
    this.conflict.set(null);
  }

  protected pick(p: PatientSummary): void {
    this.forgetAnswers();
    this.patient.set({ id: p.id, name: fullName(p), fromAddress: false });
    this.patientError.set('');
    this.results.set([]);
    this.searchState.set('idle');
    this.searchTerm.setValue('');
  }

  /** Another patient starts from the form as it was opened: nothing typed for this one goes with them. */
  protected changePatient(): void {
    // The answer on its way belongs to this patient: keep them on screen until it is known.
    if (this.saving()) {
      return;
    }
    const clear = () => this.startOver();
    if (JSON.stringify(this.form.getRawValue()) === this.baseline && !this.searchTerm.value.trim()) {
      clear();
    } else {
      this.unsaved.whenCanClose(clear);
    }
  }

  private startOver(): void {
    this.forgetAnswers();
    this.patient.set(null);
    this.patientError.set('');
    this.form.reset(JSON.parse(this.baseline));
    this.searchTerm.setValue('');
    this.submitted.set(false);
    this.durationAutofilled = false;
    this.serviceId.set(this.form.controls.serviceId.value);
    if (this.form.controls.date.value !== this.dateValue()) {
      this.onDateChange(this.form.controls.date.value);
    }
  }

  protected fieldError(name: 'date' | 'time' | 'duration' | 'reason' | 'adminNotes'): string | null {
    const c = this.form.controls[name];
    if (!(c.touched || this.submitted()) || c.valid) {
      return null;
    }
    if (c.hasError('required')) {
      return name === 'date' ? 'Indica la fecha.' : 'Indica la hora.';
    }
    if (name === 'duration') {
      return 'La duración debe estar entre 5 y 480 minutos.';
    }
    return name === 'reason' ? 'Máximo 200 caracteres.' : 'Máximo 500 caracteres.';
  }

  protected serviceOrReasonError(): string | null {
    if (!this.submitted()) {
      return null;
    }
    const { serviceId, reason } = this.form.getRawValue();
    return serviceId || reason.trim() ? null : 'Selecciona un servicio o escribe el motivo.';
  }

  protected durationRequiredError(): string | null {
    if (!this.submitted()) {
      return null;
    }
    const v = this.form.controls.duration.value;
    return v === null && !this.selectedService()?.suggestedDurationMinutes
      ? 'Indica la duración: el servicio no tiene una duración sugerida.'
      : null;
  }

  /** Leaving was confirmed before the request left: it never will. */
  protected abandon(): void {
    if (this.phase() === 'registering' || this.phase() === 'ready') {
      this.registering?.unsubscribe();
      this.held.set(null);
      this.dropUnsent();
      const earlier = this.unresolved()?.write;
      if (earlier) {
        this.checks.release(earlier);
      }
      this.phase.set('idle');
    }
  }

  private dropUnsent(): void {
    if (this.unsentKey) {
      this.checks.forget(this.unsentKey);
      this.unsentKey = null;
    }
  }

  protected submit(): void {
    if (this.saving() || this.patientLoading() || this.pending() || this.savedLate() || this.blocked()) {
      return;
    }
    this.submitted.set(true);
    this.conflict.set(null);
    this.formError.set(null);
    const p = this.patient();
    if (!p) {
      this.patientError.set('Selecciona un paciente.');
    }
    if (this.form.invalid || !p || this.serviceOrReasonError() || this.durationRequiredError()) {
      return;
    }
    if (p.fromAddress && p.id.toLowerCase() !== this.patientId()?.toLowerCase()) {
      this.startOver();
      this.patientError.set('El paciente no coincide con la dirección. Vuelve a abrir la nueva cita desde su ficha.');
      return;
    }
    const v = this.form.getRawValue();
    const startsAt = zonedToUtcIso(v.date, v.time, this.tz());
    const earlier = this.unresolved()?.write; // only reachable as an identical resend
    const key = earlier ? (earlier.context as AppointmentAttempt).key : crypto.randomUUID();
    const attempt: AppointmentAttempt = { form: v, key, startsAt };
    const request = {
      patientId: p.id,
      serviceId: v.serviceId || null,
      reason: v.reason.trim() || null,
      startsAt,
      durationMinutes: v.duration,
      adminNotes: v.adminNotes.trim() || null,
    };
    const write: ClinicalWrite = { patientId: p.id, section: 'agenda', form: 'appointment', what: 'una cita', context: attempt, supersedes: earlier };
    const release = () => earlier && this.checks.release(earlier);
    if (earlier) {
      this.checks.hold(earlier);
    }
    this.unread = null;
    this.restored.set(null);
    this.offered.set(null);
    const send = () => {
      this.unsentKey = null;
      this.phase.set('sending');
      this.sent.set(write);
      // No takeUntilDestroyed: a write already sent is never cancelled. If the screen is left, its result becomes a notice.
      this.api
        .create({ ...request, idempotencyKey: key })
        .pipe(
          // Here and not below, so that it also happens when the screen is no longer there.
          tap({
            next: release,
            error: (e) => {
              release();
              if (!isUncertain(e)) {
                this.checks.drop(write);
              }
            },
            complete: release,
          }),
          this.writes.track(write, this.destroyRef),
        )
        .subscribe({
          next: (created) => {
            this.phase.set('idle');
            if (created.status === 'CANCELADA') {
              this.writes.reportCancelled(write, created.id); // the earlier send did create it, and it was cancelled since
              return;
            }
            this.savedWrite.set(write);
            if (earlier) {
              this.writes.resolve(earlier); // same key: this is the answer to it too
            }
            this.resume.set(null); // an earlier attempt asked back meanwhile stays on its notice
            // Another exit is being asked about or is already under way: that destination wins over the appointment.
            if (this.unsaved.asking() || this.router.currentNavigation()) {
              this.writes.reportSaved(write, created);
              return;
            }
            this.checks.seen(write);
            void this.router.navigate(['/citas', created.id]);
          },
          error: (e) => {
            this.phase.set('idle');
            if (isUncertain(e)) {
              this.writes.report(write, e); // kept until the server settles it, on this screen or any other
              this.loadBusy();
              return;
            }
            if (this.unsaved.asking() || this.router.currentNavigation()) {
              this.unread = { write, error: e };
            }
            const msg = clinicalError(e, 'No se pudo guardar la cita.');
            // A refusal with a code is about the operation itself, not about the slot.
            if (e?.status === 409 && !e?.error?.code) {
              this.conflict.set(msg);
            } else {
              this.formError.set(msg);
            }
          },
        });
    };
    // Registered before sending, so that the server can tell what became of it. Until the request leaves, this can be
    // abandoned: leaving the screen or ending the session means it is never sent.
    this.phase.set('registering');
    this.unsentKey = earlier ? null : key;
    this.registering = this.api
      .registerOperation(key, request)
      .pipe(
        timeout(OPERATION_TIMEOUT_MS),
        catchError((e) => throwError(() => notSent(e))),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: () => {
          if (this.unsaved.asking() || this.router.currentNavigation()) {
            this.phase.set('ready');
            this.held.set(send);
          } else {
            send();
          }
        },
        error: (e) => {
          release();
          this.phase.set('idle');
          if (e.status === 424) {
            this.dropUnsent(); // the registration may have arrived
          } else {
            this.unsentKey = null;
            this.checks.recover(); // another send of this patient is open: show it
          }
          this.formError.set(clinicalError(e, 'No se pudo guardar la cita.'));
        },
      });
  }
}
