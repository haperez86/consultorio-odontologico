import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { IconComponent } from '../../shared/ui/icon.component';
import { TONE_ICONS } from '../../shared/ui/status-badge.component';
import { initialOf, patientResponse, statusParts } from './agenda-filters';
import { formatTimeRange } from './agenda-dates';
import { AppointmentResponse, appointmentTitle, statusTone } from './agenda.models';

/**
 * Contenido de una cita en la cuadrícula. El nombre, el estado y la respuesta del paciente se ven siempre; la hora y el
 * servicio se añaden cuando hay espacio (la posición del bloque ya indica la hora). El bloque aporta el nombre accesible.
 */
@Component({
  selector: 'app-appointment-block',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [IconComponent],
  template: `
    <span class="appt__in" [class.has-resp]="response()">
      <span class="appt__name"><span class="first" [attr.data-ini]="initial()"><span class="full">{{ appointment().patient.firstName }}</span></span> {{ appointment().patient.lastName }}</span>
      <span class="appt__state"><sn-icon [name]="icon()" /><span>{{ state().main }}<span class="full">{{ state().rest }}</span></span></span>
      @if (response(); as r) {
        <span [class]="'appt__resp tone-' + r.tone"><sn-icon [name]="toneIcons[r.tone]" /><span class="full">{{ r.label }}</span><span class="ini">{{ r.short }}</span></span>
      }
      <span class="appt__time">{{ range() }}</span>
      <span class="appt__svc">{{ title() }}</span>
    </span>
  `,
  styleUrl: './appointment-block.component.scss',
})
export class AppointmentBlockComponent {
  readonly appointment = input.required<AppointmentResponse>();
  readonly tz = input.required<string>();

  protected readonly toneIcons = TONE_ICONS;
  protected readonly initial = computed(() => initialOf(this.appointment().patient.firstName));
  protected readonly state = computed(() => statusParts(this.appointment().status));
  protected readonly icon = computed(() => TONE_ICONS[statusTone(this.appointment().status)]);
  protected readonly response = computed(() => patientResponse(this.appointment()));
  protected readonly range = computed(() => formatTimeRange(this.appointment().startsAt, this.appointment().endsAt, this.tz()));
  protected readonly title = computed(() => appointmentTitle(this.appointment()));
}
