import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';
import { SessionService } from '../../core/auth/session.service';
import { IconComponent } from '../../shared/ui/icon.component';
import { SheetComponent } from '../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';
import { formatDateTime, fullName } from '../../shared/util/format';
import { errorMessage } from '../../shared/util/http-errors';
import { AgendaApi } from './agenda-api.service';
import {
  ACTION_LABELS,
  AppointmentAction,
  TRANSITION_TARGET,
  allowedActions,
} from './agenda-actions';
import { dayKey, formatDayLong, formatTimeRange, zonedToUtcIso } from './agenda-dates';
import {
  AppointmentDetail,
  REMINDER_LABELS,
  appointmentTitle,
  blockedReasonLabel,
  confirmationView,
  deliveryLabel,
  eventLabel,
  statusLabel,
  statusTone,
} from './agenda.models';
import { AppointmentOrigin } from './appointment-origin.service';
import { ClinicTimezone } from './clinic-timezone.service';
import { HoursWarningComponent } from './hours-warning.component';

type SheetKind = 'cancel' | 'reschedule' | null;

/**
 * Detalle y gestión de la cita (S6-S8). La UI solo habilita/oculta acciones por estado y permiso como ayuda
 * (`allowedActions`); el backend valida transiciones, permisos y cruces.
 */
@Component({
  selector: 'app-appointment-detail-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [IconComponent, ReactiveFormsModule, RouterLink, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent, HoursWarningComponent],
  templateUrl: './appointment-detail.page.html',
  styleUrl: './appointment-detail.page.scss',
})
export class AppointmentDetailPage implements OnInit {
  private readonly api = inject(AgendaApi);
  private readonly fb = inject(FormBuilder);
  private readonly router = inject(Router);
  private readonly session = inject(SessionService);
  private readonly clinicTz = inject(ClinicTimezone);
  private readonly origins = inject(AppointmentOrigin);

  /** Parámetro de ruta :id (withComponentInputBinding). */
  readonly id = input.required<string>();

  protected readonly tz = this.clinicTz.zone;
  /** Pantalla desde la que se abrió la cita (Panel, Agenda o ficha del paciente). */
  protected readonly origin = signal(this.origins.current());
  protected readonly backTo = computed(() => this.router.parseUrl(this.origin().url));
  private loadSub?: Subscription;
  protected readonly labels = ACTION_LABELS;
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly appt = signal<AppointmentDetail | null>(null);
  protected readonly sheet = signal<SheetKind>(null);
  protected readonly busy = signal(false);
  protected readonly actionError = signal<string | null>(null);
  protected readonly sheetError = signal<string | null>(null);
  protected readonly sheetSubmitted = signal(false);

  protected readonly deliveryLabel = deliveryLabel;
  /** Respuesta del paciente por WhatsApp. No cambia el estado de la cita: lo decide el personal. */
  protected readonly confirmation = computed(() => {
    const c = this.appt()?.confirmation;
    return c ? { data: c, view: confirmationView(c) } : null;
  });

  protected readonly perms = computed(() => {
    this.session.user();
    return {
      write: this.session.hasPermission('appointment:write'),
      attend: this.session.hasPermission('appointment:attend'),
      patientRead: this.session.hasPermission('patient:read'),
    };
  });

  protected readonly actions = computed(() => {
    const a = this.appt();
    const p = this.perms();
    return a ? allowedActions(a.status, { write: p.write, attend: p.attend }) : [];
  });
  /** Acciones directas (los botones de cancelar/reprogramar abren una hoja con motivo). */
  protected readonly directActions = computed(() => this.actions().filter((x) => x !== 'cancel' && x !== 'reschedule'));
  protected readonly canCancel = computed(() => this.actions().includes('cancel'));
  protected readonly canReschedule = computed(() => this.actions().includes('reschedule'));

  protected readonly cancelReason = this.fb.nonNullable.control('', [
    Validators.required,
    Validators.minLength(5),
    Validators.maxLength(300),
  ]);
  protected readonly reschedule = this.fb.group({
    date: this.fb.nonNullable.control('', [Validators.required]),
    time: this.fb.nonNullable.control('', [Validators.required]),
    duration: this.fb.control<number | null>(null, [Validators.min(5), Validators.max(480)]),
    reason: this.fb.nonNullable.control('', [Validators.required, Validators.minLength(5), Validators.maxLength(300)]),
  });

  protected readonly title = computed(() => {
    const a = this.appt();
    return a ? appointmentTitle(a) : '';
  });
  protected readonly patientName = computed(() => {
    const a = this.appt();
    return a ? fullName(a.patient) : '';
  });
  protected readonly dateText = computed(() => {
    const a = this.appt();
    return a ? formatDayLong(dayKey(a.startsAt, this.tz())) : '';
  });
  protected readonly timeText = computed(() => {
    const a = this.appt();
    return a ? formatTimeRange(a.startsAt, a.endsAt, this.tz()) : '';
  });
  protected readonly canSimulate = computed(() => {
    const a = this.appt();
    return this.actions().includes('simulate-reminder') && a?.reminder?.status === 'SCHEDULED';
  });

  protected readonly formatDateTime = formatDateTime;
  protected readonly statusLabel = statusLabel;
  protected readonly statusTone = statusTone;
  protected readonly eventLabel = eventLabel;
  protected readonly reminderLabels = REMINDER_LABELS;
  protected readonly blockedReasonLabel = blockedReasonLabel;

  constructor() {
    // Angular reutiliza la pantalla al pasar de una cita a otra (reprogramada desde / a): se vuelve a cargar todo.
    effect(() => {
      this.id();
      untracked(() => {
        this.origin.set(this.origins.forCurrentEntry());
        this.appt.set(null);
        this.actionError.set(null);
        this.sheet.set(null);
        this.load();
      });
    });
    inject(DestroyRef).onDestroy(() => this.loadSub?.unsubscribe());
  }

  ngOnInit(): void {
    this.clinicTz.load();
  }

  protected load(): void {
    this.status.set('loading');
    this.loadSub?.unsubscribe();
    this.loadSub = this.api.get(this.id()).subscribe({
      next: (a) => {
        this.appt.set(a);
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudo cargar la cita.'));
        this.status.set('error');
      },
    });
  }

  private refresh(): void {
    this.loadSub?.unsubscribe();
    this.loadSub = this.api.get(this.id()).subscribe({
      next: (a) => this.appt.set(a),
      error: (e) => this.actionError.set(errorMessage(e, 'No se pudo actualizar la cita.')),
    });
  }

  protected run(action: AppointmentAction): void {
    if (action === 'cancel') {
      this.openCancel();
      return;
    }
    if (action === 'reschedule') {
      this.openReschedule();
      return;
    }
    this.actionError.set(null);
    this.busy.set(true);
    const target = TRANSITION_TARGET[action];
    const request = action === 'simulate-reminder'
      ? this.api.simulateReminder(this.id())
      : this.api.transition(this.id(), { to: target! });
    request.subscribe({
      next: () => {
        this.busy.set(false);
        this.refresh();
      },
      error: (e) => {
        this.busy.set(false);
        this.actionError.set(errorMessage(e, 'No se pudo completar la acción.'));
      },
    });
  }

  protected openCancel(): void {
    this.cancelReason.reset('');
    this.sheetError.set(null);
    this.sheetSubmitted.set(false);
    this.sheet.set('cancel');
  }

  protected openReschedule(): void {
    const a = this.appt();
    this.reschedule.reset({ date: '', time: '', duration: a?.durationMinutes ?? null, reason: '' });
    this.sheetError.set(null);
    this.sheetSubmitted.set(false);
    this.sheet.set('reschedule');
  }

  protected closeSheet(): void {
    this.sheet.set(null);
  }

  protected submitCancel(): void {
    this.sheetSubmitted.set(true);
    if (this.cancelReason.invalid) {
      return;
    }
    this.busy.set(true);
    this.sheetError.set(null);
    this.api.transition(this.id(), { to: 'CANCELADA', reason: this.cancelReason.value.trim() }).subscribe({
      next: () => {
        this.busy.set(false);
        this.sheet.set(null);
        this.refresh();
      },
      error: (e) => {
        this.busy.set(false);
        this.sheetError.set(errorMessage(e, 'No se pudo cancelar la cita.'));
      },
    });
  }

  protected submitReschedule(): void {
    this.sheetSubmitted.set(true);
    if (this.reschedule.invalid) {
      return;
    }
    const v = this.reschedule.getRawValue();
    this.busy.set(true);
    this.sheetError.set(null);
    this.api
      .reschedule(this.id(), {
        startsAt: zonedToUtcIso(v.date, v.time, this.tz()),
        durationMinutes: v.duration,
        reason: v.reason.trim(),
      })
      .subscribe({
        next: (created) => {
          this.busy.set(false);
          this.sheet.set(null);
          void this.router.navigate(['/citas', created.id]);
        },
        error: (e) => {
          this.busy.set(false);
          // 409 (franja ocupada o transición no permitida): se muestra el mensaje del servidor y se puede cambiar la hora.
          this.sheetError.set(errorMessage(e, 'No se pudo reprogramar la cita.'));
        },
      });
  }

  protected rescheduleError(name: 'date' | 'time' | 'duration' | 'reason'): string | null {
    const c = this.reschedule.controls[name];
    if (!(c.touched || this.sheetSubmitted()) || c.valid) {
      return null;
    }
    switch (name) {
      case 'date': return 'Indica la nueva fecha.';
      case 'time': return 'Indica la nueva hora.';
      case 'duration': return 'La duración debe estar entre 5 y 480 minutos.';
      default: return 'Escribe el motivo de la reprogramación (entre 5 y 300 caracteres).';
    }
  }

  protected cancelError(): string | null {
    return (this.cancelReason.touched || this.sheetSubmitted()) && this.cancelReason.invalid
      ? 'Escribe el motivo de la cancelación (entre 5 y 300 caracteres).'
      : null;
  }
}
