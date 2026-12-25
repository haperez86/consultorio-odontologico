import { ChangeDetectionStrategy, Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { SessionService } from '../../core/auth/session.service';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';
import { fullName } from '../../shared/util/format';
import { errorMessage } from '../../shared/util/http-errors';
import { PatientSummary } from '../patients/patient.models';
import { PatientsApi } from '../patients/patients-api.service';
import { ServiceResponse } from '../services/service.models';
import { ServicesApi } from '../services/services-api.service';
import { AgendaApi } from './agenda-api.service';
import { formatTimeRange, todayKey, utcRange, addDays, zonedToUtcIso } from './agenda-dates';
import { AppointmentResponse, appointmentTitle, occupiesSlot } from './agenda.models';
import { AppointmentOrigin } from './appointment-origin.service';
import { ClinicTimezone } from './clinic-timezone.service';

/**
 * Nueva cita (S6). Una columna en móvil con barra de acciones pegajosa. La disponibilidad la decide el
 * backend (409 "franja ocupada"); aquí solo se muestran las franjas ocupadas del día como ayuda.
 */
@Component({
  selector: 'app-appointment-form-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, RouterLink, StateMessageComponent, StickyActionsComponent],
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
  protected readonly patient = signal<{ id: string; name: string } | null>(null);
  protected readonly patientError = signal('');

  protected readonly services = signal<ServiceResponse[]>([]);
  protected readonly servicesFailed = signal(false);
  protected readonly dayBusy = signal<AppointmentResponse[]>([]);

  protected readonly submitted = signal(false);
  protected readonly saving = signal(false);
  protected readonly conflict = signal<string | null>(null);
  protected readonly formError = signal<string | null>(null);

  private durationAutofilled = false;

  protected readonly selectedService = computed(() => {
    const id = this.serviceId();
    return this.services().find((s) => s.id === id) ?? null;
  });
  private readonly serviceId = signal('');
  private readonly dateValue = signal(this.form.controls.date.value);

  protected readonly busyText = computed(() =>
    this.dayBusy()
      .filter((a) => occupiesSlot(a.status))
      .map((a) => ({ id: a.id, range: formatTimeRange(a.startsAt, a.endsAt, this.tz()), title: appointmentTitle(a) })),
  );

  ngOnInit(): void {
    this.clinicTz.load();
    this.servicesApi.list(true).subscribe({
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
    const preset = this.patientId();
    if (preset) {
      this.patientsApi.get(preset).subscribe({
        next: (p) => {
          if (p.status !== 'ACTIVE') {
            this.patientError.set('El paciente está inactivo y no se pueden programar citas.');
            return;
          }
          this.patient.set({ id: p.id, name: fullName(p) });
        },
        error: (e) => this.patientError.set(errorMessage(e, 'No se pudo cargar el paciente.')),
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
    this.api.list(range).subscribe({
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
    this.patientsApi.list({ q, status: 'ACTIVE', page: 0, size: 10 }).subscribe({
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

  protected pick(p: PatientSummary): void {
    this.patient.set({ id: p.id, name: fullName(p) });
    this.patientError.set('');
    this.results.set([]);
    this.searchState.set('idle');
    this.searchTerm.setValue('');
  }

  protected changePatient(): void {
    this.patient.set(null);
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

  protected submit(): void {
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
    const v = this.form.getRawValue();
    const startsAt = zonedToUtcIso(v.date, v.time, this.tz());
    this.saving.set(true);
    this.api
      .create({
        patientId: p.id,
        serviceId: v.serviceId || null,
        reason: v.reason.trim() || null,
        startsAt,
        durationMinutes: v.duration,
        adminNotes: v.adminNotes.trim() || null,
      })
      .subscribe({
        next: (created) => {
          this.saving.set(false);
          void this.router.navigate(['/citas', created.id]);
        },
        error: (e) => {
          this.saving.set(false);
          const msg = errorMessage(e, 'No se pudo guardar la cita.');
          if (e?.status === 409) {
            this.conflict.set(msg);
          } else {
            this.formError.set(msg);
          }
        },
      });
  }
}
