import { ChangeDetectionStrategy, Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { SessionService } from '../../core/auth/session.service';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { errorMessage } from '../../shared/util/http-errors';
import { AgendaApi } from '../agenda/agenda-api.service';
import { addDays, todayKey, utcRange } from '../agenda/agenda-dates';
import { AppointmentCardComponent } from '../agenda/appointment-card.component';
import { AppointmentResponse } from '../agenda/agenda.models';
import { ClinicTimezone } from '../agenda/clinic-timezone.service';

/** Rango que consulta el bloque (el backend admite máx. 62 días por consulta). */
export const PATIENT_APPOINTMENTS_RANGE_DAYS = 60;

/**
 * Bloque "Citas" de la ficha del paciente: próximas (60 días) y recientes (60 días atrás),
 * con acceso a "Nueva cita" del paciente (?patientId=).
 */
@Component({
  selector: 'app-patient-appointments',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, StateMessageComponent, AppointmentCardComponent],
  template: `
    <section class="sn-card sn-card--flat sn-section" aria-labelledby="appts-title" [attr.data-patient-id]="patientId()">
      <div class="head">
        <h2 id="appts-title">Citas</h2>
        @if (canWrite()) {
          <a class="sn-btn sn-btn--gold sn-btn--sm" routerLink="/agenda/nueva" [queryParams]="{ patientId: patientId() }">Nueva cita</a>
        }
      </div>
      @switch (status()) {
        @case ('loading') { <sn-state kind="loading" message="Cargando citas…" /> }
        @case ('error') { <sn-state kind="error" [message]="loadError()" (retry)="load()" /> }
        @default {
          @if (upcoming().length === 0 && past().length === 0) {
            <sn-state kind="empty" message="El paciente no tiene citas en los últimos ni en los próximos 60 días." />
          } @else {
            <h3 class="sub">Próximas</h3>
            @if (upcoming().length === 0) {
              <p class="sn-hint">Sin citas próximas.</p>
            } @else {
              <ul class="list" aria-label="Citas próximas">
                @for (a of upcoming(); track a.id) {
                  <li>
                    <p class="day">{{ dayLabel(a) }}</p>
                    <app-appointment-card [appointment]="a" [timeZone]="tz()" [showPatient]="false" />
                  </li>
                }
              </ul>
            }
            <h3 class="sub">Recientes</h3>
            @if (past().length === 0) {
              <p class="sn-hint">Sin citas recientes.</p>
            } @else {
              <ul class="list" aria-label="Citas recientes">
                @for (a of past(); track a.id) {
                  <li>
                    <p class="day">{{ dayLabel(a) }}</p>
                    <app-appointment-card [appointment]="a" [timeZone]="tz()" [showPatient]="false" />
                  </li>
                }
              </ul>
            }
          }
        }
      }
    </section>
  `,
  styles: `
    .head { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 0.5rem; }
    .sub { margin: 1rem 0 0.5rem; font-size: 1rem; color: var(--sn-gold-dark); }
    .list { list-style: none; margin: 0; padding: 0; display: grid; gap: 0.5rem; }
    .day { margin: 0 0 0.15rem; font-size: 0.85rem; color: var(--sn-text-muted); }
    @media (min-width: 768px) {
      li { display: grid; grid-template-columns: 6.5rem 1fr; align-items: center; gap: 0.75rem; }
      .day { margin: 0; font-weight: 600; }
    }
  `,
})
export class PatientAppointmentsSlot implements OnInit {
  private readonly api = inject(AgendaApi);
  private readonly session = inject(SessionService);
  private readonly clinicTz = inject(ClinicTimezone);

  readonly patientId = input.required<string>();

  protected readonly tz = this.clinicTz.zone;
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly upcoming = signal<AppointmentResponse[]>([]);
  protected readonly past = signal<AppointmentResponse[]>([]);
  protected readonly canWrite = computed(() => {
    this.session.user();
    return this.session.hasPermission('appointment:write');
  });

  ngOnInit(): void {
    this.clinicTz.load();
    this.load();
  }

  protected load(): void {
    this.status.set('loading');
    const today = todayKey(this.tz());
    const next = utcRange(today, addDays(today, PATIENT_APPOINTMENTS_RANGE_DAYS), this.tz());
    const previous = utcRange(addDays(today, -PATIENT_APPOINTMENTS_RANGE_DAYS), today, this.tz());
    let pending = 2;
    let failed = false;
    const done = () => {
      if (--pending === 0 && !failed) {
        this.status.set('ready');
      }
    };
    const fail = (e: unknown) => {
      failed = true;
      this.loadError.set(errorMessage(e, 'No se pudieron cargar las citas del paciente.'));
      this.status.set('error');
    };
    this.api.list({ ...next, patientId: this.patientId() }).subscribe({
      next: (list) => {
        this.upcoming.set(list);
        done();
      },
      error: fail,
    });
    this.api.list({ ...previous, patientId: this.patientId() }).subscribe({
      next: (list) => {
        this.past.set([...list].reverse()); // más reciente primero
        done();
      },
      error: fail,
    });
  }

  protected dayLabel(a: AppointmentResponse): string {
    return new Intl.DateTimeFormat('es-CO', { dateStyle: 'medium', timeZone: this.tz() }).format(new Date(a.startsAt));
  }
}
