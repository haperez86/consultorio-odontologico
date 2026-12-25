import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { AppointmentRowComponent } from '../../shared/ui/appointment-row.component';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { errorMessage } from '../../shared/util/http-errors';
import { AgendaApi } from '../agenda/agenda-api.service';
import { addDays, dayKey, formatDayLong, todayKey, utcRange } from '../agenda/agenda-dates';
import { appointmentRow } from '../agenda/appointment-row';
import { AppointmentResponse, AppointmentStatus } from '../agenda/agenda.models';
import { ClinicTimezone } from '../agenda/clinic-timezone.service';

/** Rango que consulta el bloque (el backend admite máx. 62 días por consulta). */
export const PATIENT_APPOINTMENTS_RANGE_DAYS = 60;
/** Citas visibles de cada lista antes de pedir las demás. */
const VISIBLE = 3;
/** Estados en los que la cita ya no va a ocurrir, aunque su hora no haya pasado. */
const CLOSED: ReadonlySet<AppointmentStatus> = new Set<AppointmentStatus>(['COMPLETADA', 'CANCELADA', 'REPROGRAMADA', 'NO_ASISTIO']);
const IN_PROGRESS: ReadonlySet<AppointmentStatus> = new Set<AppointmentStatus>(['EN_RECEPCION', 'EN_ATENCION']);

/**
 * Bloque "Citas" de la ficha: la próxima destacada, las que siguen y las anteriores o canceladas (60 días a cada lado).
 * Solo consulta y abre citas; «Nueva cita» está en el encabezado de la ficha.
 */
@Component({
  selector: 'app-patient-appointments',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [NgTemplateOutlet, StateMessageComponent, AppointmentRowComponent],
  template: `
    <section class="sn-card sn-card--flat sn-section" aria-labelledby="appts-title" [attr.data-patient-id]="patientId()">
      <h2 id="appts-title">Citas</h2>
      @switch (status()) {
        @case ('loading') { <sn-state kind="loading" message="Cargando citas…" /> }
        @case ('error') { <sn-state kind="error" [message]="loadError()" (retry)="load()" /> }
        @default {
          @if (next(); as a) {
            <div class="next">
              <h3>{{ inProgress(a) ? 'Cita en curso' : 'Próxima cita' }}</h3>
              <p class="next__day">{{ dayLong(a) }}</p>
              <ng-container [ngTemplateOutlet]="line" [ngTemplateOutletContext]="{ $implicit: a }" />
            </div>
          } @else if (past().length === 0) {
            <p class="none">El paciente no tiene citas en los últimos ni en los próximos 60 días.</p>
          } @else {
            <p class="none">Sin citas en los próximos 60 días.</p>
          }
          @if (later().length > 0) {
            <h3>Después</h3>
            <ng-container [ngTemplateOutlet]="list" [ngTemplateOutletContext]="{ $implicit: later(), all: allLater(), label: 'Citas siguientes' }" />
            @if (later().length > visible && !allLater()) {
              <button type="button" class="sn-btn sn-btn--text more" (click)="allLater.set(true)">Ver las {{ later().length }} siguientes</button>
            }
          }
          @if (past().length > 0) {
            <h3>Anteriores y canceladas <span class="range">Últimos 60 días</span></h3>
            <ng-container [ngTemplateOutlet]="list" [ngTemplateOutletContext]="{ $implicit: past(), all: allPast(), label: 'Citas anteriores y canceladas' }" />
            @if (past().length > visible && !allPast()) {
              <button type="button" class="sn-btn sn-btn--text more" (click)="allPast.set(true)">Ver las {{ past().length }} anteriores</button>
            }
          }
        }
      }
    </section>

    <ng-template #list let-items let-all="all" let-label="label">
      <ul [attr.aria-label]="label">
        @for (a of all ? items : items.slice(0, visible); track a.id) {
          <li>
            <p class="day">{{ dayOnly(a) }}</p>
            <ng-container [ngTemplateOutlet]="line" [ngTemplateOutletContext]="{ $implicit: a }" />
          </li>
        }
      </ul>
    </ng-template>

    <ng-template #line let-a>
      @let r = row(a);
      <sn-appointment-row [time]="r.time" [service]="r.service" [status]="r.status" [response]="r.response"
        [note]="r.note" [noteWarn]="r.noteWarn" [link]="['/citas', a.id]" />
    </ng-template>
  `,
  styles: `
    h2 { margin: 0; }
    h3 { margin: var(--sn-space-4) 0 0; font-size: var(--sn-fs-md); color: var(--sn-text-muted); }
    .range { margin-left: var(--sn-space-1); font-size: var(--sn-fs-sm); font-weight: 400; }
    .next h3 { margin-top: var(--sn-space-2); }
    .next__day { margin: 0; font-size: var(--sn-fs-lg); font-weight: 600; }
    .none { margin: var(--sn-space-2) 0 0; color: var(--sn-text-muted); }
    sn-state { display: block; margin-top: var(--sn-space-3); }
    ul { list-style: none; margin: 0; padding: 0; }
    .day { margin: var(--sn-space-2) 0 0; font-size: var(--sn-fs-md); font-weight: 600; }
    sn-appointment-row { margin-inline: calc(-1 * var(--sn-space-3)); } /* el texto de la fila se alinea con los títulos */
    .more { margin-top: var(--sn-space-1); padding-inline: 0; }
  `,
})
export class PatientAppointmentsSlot implements OnInit {
  private readonly destroyRef = inject(DestroyRef);
  private readonly api = inject(AgendaApi);
  private readonly clinicTz = inject(ClinicTimezone);

  readonly patientId = input.required<string>();

  protected readonly visible = VISIBLE;
  protected readonly tz = this.clinicTz.zone;
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly allLater = signal(false);
  protected readonly allPast = signal(false);
  /** Respuestas del servidor: de hoy en adelante y de los días anteriores. */
  private readonly ahead = signal<AppointmentResponse[]>([]);
  private readonly behind = signal<AppointmentResponse[]>([]);
  private readonly loadedAt = signal(0);

  private readonly upcoming = computed(() => this.ahead().filter((a) => this.canHappen(a)));
  protected readonly next = computed(() => this.upcoming().at(0) ?? null);
  protected readonly later = computed(() => this.upcoming().slice(1));
  /** La más reciente primero. */
  protected readonly past = computed(() =>
    [...this.ahead().filter((a) => !this.canHappen(a)), ...this.behind()].sort((a, b) => Date.parse(b.startsAt) - Date.parse(a.startsAt)),
  );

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
        this.loadedAt.set(Date.now());
        this.status.set('ready');
      }
    };
    const fail = (e: unknown) => {
      failed = true;
      this.loadError.set(errorMessage(e, 'No se pudieron cargar las citas del paciente.'));
      this.status.set('error');
    };
    this.api.list({ ...next, patientId: this.patientId() }).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (list) => {
        this.ahead.set(byStart(list));
        done();
      },
      error: fail,
    });
    this.api.list({ ...previous, patientId: this.patientId() }).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (list) => {
        this.behind.set(list);
        done();
      },
      error: fail,
    });
  }

  protected row(a: AppointmentResponse) {
    return appointmentRow(a, this.tz());
  }

  protected inProgress(a: AppointmentResponse): boolean {
    return IN_PROGRESS.has(a.status);
  }

  /** «Mañana, jueves, 24 de diciembre» en la zona del consultorio. */
  protected dayLong(a: AppointmentResponse): string {
    const key = dayKey(a.startsAt, this.tz());
    const today = todayKey(this.tz());
    const near = key === today ? 'Hoy, ' : key === addDays(today, 1) ? 'Mañana, ' : '';
    return near ? near + formatDayLong(key) : this.dayOnly(a);
  }

  protected dayOnly(a: AppointmentResponse): string {
    const day = formatDayLong(dayKey(a.startsAt, this.tz()));
    return day.charAt(0).toUpperCase() + day.slice(1);
  }

  /** Sigue pendiente: no está cerrada y su hora no ha terminado, o el paciente ya está en el consultorio. */
  private canHappen(a: AppointmentResponse): boolean {
    return !CLOSED.has(a.status) && (IN_PROGRESS.has(a.status) || Date.parse(a.endsAt) > this.loadedAt());
  }
}

function byStart(list: AppointmentResponse[]): AppointmentResponse[] {
  return [...list].sort((a, b) => Date.parse(a.startsAt) - Date.parse(b.startsAt));
}
