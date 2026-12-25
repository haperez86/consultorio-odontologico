import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { StatusBadgeComponent } from '../../shared/ui/status-badge.component';
import { fullName } from '../../shared/util/format';
import { formatTimeRange } from './agenda-dates';
import {
  AppointmentResponse,
  REMINDER_LABELS,
  appointmentTitle,
  blockedReasonLabel,
  confirmationView,
  occupiesSlot,
  showsConfirmation,
  statusLabel,
  statusTone,
} from './agenda.models';

/**
 * Tarjeta de cita (agenda móvil, semana, ficha del paciente): hora, paciente, servicio/motivo,
 * estado (icono + texto) y alerta de recordatorio. Toda la tarjeta enlaza al detalle (objetivo táctil amplio).
 */
@Component({
  selector: 'app-appointment-card',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, StatusBadgeComponent],
  template: `
    <a class="appt" [class.appt--free]="!occupies()" [routerLink]="['/citas', appointment().id]">
      <span class="appt__time">{{ time() }}</span>
      <span class="appt__body" [class.appt__body--solo]="!showPatient()">
        @if (showPatient()) {
          <strong class="appt__patient">{{ patient() }}</strong>
        }
        <span class="appt__title">{{ title() }}</span>
        <span class="appt__badges">
          <sn-status-badge [label]="statusText()" [tone]="tone()" />
          @if (confirmation(); as c) {
            <sn-status-badge [label]="c.label" [tone]="c.tone" />
          }
          @if (reminderBlocked()) {
            <sn-status-badge label="Recordatorio bloqueado" tone="warn" />
          }
        </span>
        @if (reminderBlocked()) {
          <span class="appt__alert">{{ blockedText() }}</span>
        } @else if (reminderText(); as r) {
          <span class="appt__hint">{{ r }}</span>
        }
      </span>
    </a>
  `,
  styles: `
    :host { display: block; container-type: inline-size; }
    .appt {
      display: flex; gap: var(--sn-space-3); min-height: 44px; padding: var(--sn-space-3);
      color: var(--sn-text); text-decoration: none;
      background: var(--sn-white); border: 1px solid var(--sn-border);
      border-left: 5px solid var(--sn-border-strong); border-radius: var(--sn-radius);
    }
    .appt:hover { background: var(--sn-gold-soft); }
    .appt--free { border-left-color: var(--sn-border); color: var(--sn-text-muted); }
    .appt__time { flex: 0 0 5.6rem; font-weight: 700; font-variant-numeric: tabular-nums; }
    .appt__body { display: flex; flex-direction: column; gap: 0.2rem; min-width: 0; flex: 1; }
    .appt__patient { font-size: var(--sn-fs-lg); }
    .appt__badges { display: flex; flex-wrap: wrap; gap: var(--sn-space-1); }
    .appt__alert { color: var(--sn-warn); font-size: var(--sn-fs-md); }
    .appt__hint { color: var(--sn-text-muted); font-size: var(--sn-fs-sm); }
    /* Contenedor angosto (columna de la semana): hora arriba y datos debajo, sin partir el nombre. */
    @container (max-width: 20rem) {
      .appt { flex-direction: column; gap: 0.3rem; padding: var(--sn-space-2); }
      .appt__time { flex: none; font-size: var(--sn-fs-md); }
      .appt__patient { font-size: var(--sn-fs-base); }
      .appt__alert, .appt__hint { display: none; } /* el detalle del recordatorio está en la ficha de la cita */
      .appt__badges sn-status-badge { font-size: var(--sn-fs-xs); padding: 0.05rem 0.45rem; }
    }
    /* Contenedor ancho (día/lista en escritorio): columnas hora | paciente y servicio | estado. Las columnas angostas de la semana siguen apiladas. */
    @container (min-width: 34rem) {
      .appt { align-items: center; padding: var(--sn-space-2) var(--sn-space-4); }
      .appt__time { flex-basis: 8rem; font-size: var(--sn-fs-lg); }
      .appt__body {
        display: grid; grid-template-columns: minmax(0, 1fr) auto; column-gap: var(--sn-space-5); row-gap: 0.1rem; align-items: center;
        grid-template-areas: 'patient badges' 'title hint';
      }
      .appt__body--solo { grid-template-areas: 'title badges' 'title hint'; }
      .appt__body--solo .appt__title { color: var(--sn-text); font-weight: 600; }
      .appt__patient { grid-area: patient; }
      .appt__title { grid-area: title; color: var(--sn-text-muted); }
      .appt__badges { grid-area: badges; justify-self: end; }
      .appt__alert, .appt__hint { grid-area: hint; justify-self: end; }
    }
  `,
})
export class AppointmentCardComponent {
  readonly appointment = input.required<AppointmentResponse>();
  readonly timeZone = input.required<string>();
  readonly showPatient = input(true);

  protected readonly occupies = computed(() => occupiesSlot(this.appointment().status));
  protected readonly time = computed(() =>
    formatTimeRange(this.appointment().startsAt, this.appointment().endsAt, this.timeZone()),
  );
  protected readonly patient = computed(() => fullName(this.appointment().patient));
  protected readonly title = computed(() => appointmentTitle(this.appointment()));
  protected readonly statusText = computed(() => statusLabel(this.appointment().status));
  protected readonly tone = computed(() => statusTone(this.appointment().status));
  /** Respuesta del paciente por WhatsApp, aparte del estado operativo de la cita. */
  protected readonly confirmation = computed(() => {
    const a = this.appointment();
    return showsConfirmation(a) && a.confirmation ? confirmationView(a.confirmation) : null;
  });
  protected readonly reminderBlocked = computed(() => this.appointment().reminder?.status === 'BLOCKED');
  protected readonly blockedText = computed(() => blockedReasonLabel(this.appointment().reminder?.blockedReason));
  protected readonly reminderText = computed(() => {
    const r = this.appointment().reminder;
    return r && r.status !== 'BLOCKED' && r.status !== 'CANCELLED' ? REMINDER_LABELS[r.status] : null;
  });
}
