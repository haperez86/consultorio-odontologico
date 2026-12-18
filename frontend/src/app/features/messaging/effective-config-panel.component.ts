import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { StatusBadgeComponent } from '../../shared/ui/status-badge.component';
import { Connection } from './messaging.models';

interface Row {
  label: string;
  value: boolean;
}

/** Read-only view of two backend switches as the running server resolved them. Both are expected to be off. */
@Component({
  selector: 'app-effective-config-panel',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [StatusBadgeComponent],
  template: `
    <section class="panel" aria-labelledby="wa-eff-h">
      <h2 id="wa-eff-h">Configuración efectiva del backend</h2>
      <p class="sn-muted">Valores que el servidor en ejecución está usando ahora. Solo lectura: no se cambian desde aquí.</p>
      <dl class="facts">
        @for (row of rows(); track row.label) {
          <div>
            <dt>{{ row.label }}</dt>
            <dd>
              {{ row.value ? 'Sí' : 'No' }}
              @if (row.value) {
                <sn-status-badge tone="warn" label="Distinto de lo esperado (No)" />
              } @else {
                <sn-status-badge tone="ok" label="Es lo esperado" />
              }
            </dd>
          </div>
        }
      </dl>
    </section>
  `,
  styles: `
    :host { display: block; }
    .panel { padding: var(--sn-space-4); background: var(--sn-white); border: 1px solid var(--sn-border); border-radius: var(--sn-radius-lg); box-shadow: var(--sn-shadow-sm); }
    h2 { margin: 0 0 var(--sn-space-2); font-size: var(--sn-fs-lg); }
    p { margin: 0 0 var(--sn-space-3); }
    .facts { display: grid; gap: var(--sn-space-3); margin: 0; }
    .facts > div { min-width: 0; overflow-wrap: anywhere; }
    dd { margin: 0; display: flex; flex-wrap: wrap; gap: var(--sn-space-2); align-items: center; }
    @media (min-width: 768px) { .facts { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
  `,
})
export class EffectiveConfigPanelComponent {
  readonly connection = input.required<Connection>();
  protected readonly rows = computed<Row[]>(() => [
    { label: 'Mensajería habilitada', value: this.connection().messagingEnabled },
    { label: 'Correlación Meta habilitada', value: this.connection().correlationDataEnabled },
  ]);
}
