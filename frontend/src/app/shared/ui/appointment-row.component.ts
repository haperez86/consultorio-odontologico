import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { BadgeTone, StatusBadgeComponent } from './status-badge.component';

export interface RowTag {
  label: string;
  tone: BadgeTone;
}

/**
 * Fila de cita común: hora · paciente · servicio · estado · respuesta del paciente · acción.
 * Solo presenta datos; `features/agenda/appointment-row.ts` los prepara a partir de una cita.
 * Se adapta al ancho de su contenedor (no al de la pantalla) y en ninguno oculta datos.
 * La respuesta del paciente es independiente del estado: nunca lo reemplaza.
 */
@Component({
  selector: 'sn-appointment-row',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, StatusBadgeComponent],
  template: `
    <div class="row" [class.row--compact]="density() === 'compact'" [class.row--solo]="!patient()">
      <span class="time">{{ time() }}</span>
      <span class="main">
        @if (patient(); as name) { <strong class="patient">{{ name }}</strong> }
        <span class="service">{{ service() }}</span>
      </span>
      <span class="tags">
        <span class="status"><span class="sn-visually-hidden">Estado: </span><sn-status-badge [label]="status().label" [tone]="status().tone" /></span>
        <span class="response">
          @if (response(); as r) {
            <span class="sn-visually-hidden">Respuesta del paciente: </span><sn-status-badge [label]="r.label" [tone]="r.tone" />
          }
        </span>
      </span>
      @if (link(); as to) { <a class="action" [routerLink]="to" [attr.aria-label]="actionName()">{{ actionLabel() }}</a> }
      @if (note(); as text) { <span class="note" [class.note--warn]="noteWarn()">{{ text }}</span> }
    </div>
  `,
  styles: `
    :host { display: block; container-type: inline-size; }
    .row {
      position: relative; display: grid; grid-template-columns: minmax(0, 1fr) auto; align-items: center;
      grid-template-areas: 'time action' 'main main' 'tags tags' 'note note';
      gap: var(--sn-space-1) var(--sn-space-4); padding: var(--sn-space-2) var(--sn-space-3) var(--sn-space-3);
      background: var(--sn-white); border-bottom: 1px solid var(--sn-border);
    }
    .row:hover { background: var(--sn-surface); }
    .time { grid-area: time; font-weight: 700; font-variant-numeric: tabular-nums; white-space: nowrap; }
    .main { grid-area: main; display: flex; flex-direction: column; min-width: 0; }
    .patient, .row--solo .service { font-weight: 600; color: var(--sn-text); }
    .service { color: var(--sn-text-muted); }
    .tags { grid-area: tags; display: flex; flex-wrap: wrap; gap: var(--sn-space-1) var(--sn-space-2); min-width: 0; }
    .response:empty { display: none; }
    .action {
      grid-area: action; display: inline-flex; align-items: center; justify-content: flex-end; min-width: 44px; min-height: 44px;
      font-weight: 600; color: var(--sn-gold-dark); text-underline-offset: 3px;
    }
    .action::after { content: ''; position: absolute; inset: 0; } /* toda la fila abre la cita */
    .note { grid-area: note; font-size: var(--sn-fs-sm); color: var(--sn-text-muted); }
    .note--warn { color: var(--sn-warn); }
    .row--compact { row-gap: 0; padding-block: 0 var(--sn-space-2); }
    @container (min-width: 32rem) {
      .row { grid-template-columns: 7.5rem minmax(0, 1fr) auto; grid-template-areas: 'time main action' 'time tags action' '. note note'; padding-block: var(--sn-space-3); }
      .row--compact { padding-block: var(--sn-space-1); }
    }
    @container (min-width: 60rem) {
      .row {
        grid-template-columns: 7.5rem minmax(0, 1.2fr) minmax(0, 1fr) 14rem 11rem auto;
        grid-template-areas: 'time patient service status response action' '. note note note note note';
        padding-block: var(--sn-space-2);
      }
      .row--solo { grid-template-areas: 'time service service status response action' '. note note note note note'; }
      .row--compact { padding-block: 0; }
      .main, .tags { display: contents; }
      .patient { grid-area: patient; }
      .service { grid-area: service; }
      .status { grid-area: status; }
      .response { grid-area: response; }
    }
  `,
})
export class AppointmentRowComponent {
  readonly time = input.required<string>();
  /** Se omite cuando la pantalla ya identifica al paciente. */
  readonly patient = input<string | null>(null);
  readonly service = input.required<string>();
  readonly status = input.required<RowTag>();
  readonly response = input<RowTag | null>(null);
  /** `null` cuando el usuario no puede abrir la cita: la fila queda solo de lectura. */
  readonly link = input.required<string | readonly unknown[] | null>();
  readonly actionLabel = input('Ver cita');
  readonly density = input<'comfortable' | 'compact'>('comfortable');
  /** Dato adicional, por ejemplo por qué no puede salir el recordatorio. */
  readonly note = input<string | null>(null);
  readonly noteWarn = input(false);
  protected readonly actionName = computed(() => `${this.actionLabel()}: ${this.patient() ?? this.service()}, ${this.time()}`);
}
