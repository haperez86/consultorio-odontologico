import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { IconComponent } from '../../shared/ui/icon.component';
import { TONE_ICONS } from '../../shared/ui/status-badge.component';
import { initialOf, patientResponse, statusParts } from './agenda-filters';
import { AppointmentResponse, statusLabel, statusTone } from './agenda.models';
import { dayKey, dayOfMonth, formatTime } from './agenda-dates';

/** Citas visibles por celda antes de mostrar «+N más». */
const MAX_VISIBLE = 2;
const WEEKDAYS = ['lun', 'mar', 'mié', 'jue', 'vie', 'sáb', 'dom'];

/**
 * Calendario mensual (6 semanas, lunes a domingo). Presentacional: emite abrir cita, abrir día o crear en un día.
 * En móvil cada celda muestra solo el número y el total de citas; el detalle del día se ve en la vista Día.
 */
@Component({
  selector: 'app-calendar-month',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [IconComponent],
  template: `
    <div class="month" role="grid" aria-label="Calendario mensual">
      <div class="month__wd" role="row">
        @for (w of weekdays; track w) {
          <span role="columnheader">{{ w }}</span>
        }
      </div>
      <div class="month__grid">
        @for (c of cells(); track c.key) {
          <div class="cell" role="gridcell" [class.is-out]="!c.inMonth" [class.is-today]="c.today" [class.is-selected]="c.selected">
            <button type="button" class="cell__day" (click)="dayOpen.emit(c.key)" [attr.aria-label]="c.label">
              <span>{{ c.dom }}</span>
            </button>
            @if (c.count > 0) {
              <span class="cell__count" aria-hidden="true">{{ c.count }}</span>
            }
            <ul class="cell__list">
              @for (a of c.visible; track a.id) {
                <li>
                  <button type="button" class="chip" [class]="'chip tone-' + tone(a) + ' st-' + a.status" (click)="open.emit(a)"
                    [attr.aria-label]="ariaLabel(a)">
                    <span class="chip__t"><sn-icon [name]="icon(a)" />{{ time(a) }}
                      @if (response(a); as r) { <span class="chip__resp" [class]="'chip__resp tone-' + r.tone" [title]="r.label"><sn-icon [name]="toneIcons[r.tone]" /></span> }
                    </span>
                    <span class="chip__n">{{ initial(a) }} {{ a.patient.lastName }}</span>
                    <span class="chip__s">{{ state(a) }}</span>
                  </button>
                </li>
              }
            </ul>
            @if (c.more > 0) {
              <button type="button" class="cell__more" (click)="dayOpen.emit(c.key)">+{{ c.more }} más</button>
            }
          </div>
        }
      </div>
    </div>
  `,
  styleUrl: './calendar-month.component.scss',
})
export class CalendarMonthComponent {
  readonly days = input.required<string[]>();
  readonly month = input.required<string>();
  readonly selected = input.required<string>();
  readonly today = input.required<string>();
  readonly items = input.required<AppointmentResponse[]>();
  readonly tz = input.required<string>();

  readonly open = output<AppointmentResponse>();
  readonly dayOpen = output<string>();

  protected readonly weekdays = WEEKDAYS;

  protected readonly cells = computed(() => {
    const byDay = new Map<string, AppointmentResponse[]>();
    for (const a of this.items()) {
      const key = dayKey(a.startsAt, this.tz());
      byDay.set(key, [...(byDay.get(key) ?? []), a]);
    }
    return this.days().map((key) => {
      const list = (byDay.get(key) ?? []).sort((x, y) => x.startsAt.localeCompare(y.startsAt));
      return {
        key,
        dom: dayOfMonth(key),
        inMonth: key.slice(0, 7) === this.month().slice(0, 7),
        today: key === this.today(),
        selected: key === this.selected(),
        count: list.length,
        visible: list.slice(0, MAX_VISIBLE),
        more: Math.max(0, list.length - MAX_VISIBLE),
        label: `${key.split('-').reverse().join('/')}, ${list.length === 1 ? '1 cita' : list.length + ' citas'}. Abrir día.`,
      };
    });
  });

  protected readonly toneIcons = TONE_ICONS;
  protected readonly response = patientResponse;

  protected initial(a: AppointmentResponse): string {
    return initialOf(a.patient.firstName);
  }

  protected state(a: AppointmentResponse): string {
    return statusParts(a.status).main;
  }

  protected tone(a: AppointmentResponse): string {
    return statusTone(a.status);
  }

  protected icon(a: AppointmentResponse): string {
    return TONE_ICONS[statusTone(a.status)];
  }

  protected time(a: AppointmentResponse): string {
    return formatTime(a.startsAt, this.tz());
  }

  protected ariaLabel(a: AppointmentResponse): string {
    const response = patientResponse(a);
    return `${this.time(a)}, ${a.patient.firstName} ${a.patient.lastName}. Estado: ${statusLabel(a.status)}.${response ? ` Respuesta del paciente: ${response.label}.` : ''} Abrir resumen.`;
  }
}
