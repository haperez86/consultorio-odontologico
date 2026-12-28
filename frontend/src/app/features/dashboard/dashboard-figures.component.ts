import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { formatMoney } from '../../shared/util/money';

/** Clinic-wide figures of the panel; a null one belongs to a module the role cannot read and is not shown. */
@Component({
  selector: 'app-dashboard-figures',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (documents() !== null || treatments() !== null || balance() !== null) {
      <section aria-labelledby="dash-figures">
        <div class="head"><h2 id="dash-figures">Seguimiento</h2><span>Todo el consultorio</span></div>
        <dl>
          @if (documents() !== null) {
            <div><dt>Documentos por firmar</dt> <dd>{{ documents() }}</dd></div>
          }
          @if (treatments() !== null) {
            <div><dt>Tratamientos en curso</dt> <dd>{{ treatments() }}</dd></div>
          }
          @if (balance(); as owed) {
            <div><dt>Saldo por cobrar</dt> <dd>{{ money(owed) }}</dd></div>
          }
        </dl>
      </section>
    }
  `,
  styles: `
    section { margin-bottom: var(--sn-space-4); background: var(--sn-white); border: 1px solid var(--sn-border); border-radius: var(--sn-radius-lg); }
    .head { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; min-height: 52px; padding: 0 var(--sn-space-4); border-bottom: 1px solid var(--sn-border); }
    h2 { margin: 0; font-size: var(--sn-fs-lg); }
    span, dt { font-size: var(--sn-fs-sm); color: var(--sn-text-muted); }
    dl { display: grid; grid-template-columns: repeat(auto-fit, minmax(10rem, 1fr)); gap: var(--sn-space-3); margin: 0; padding: var(--sn-space-4); }
    dd { margin: 0; font-size: var(--sn-fs-lg); font-weight: 700; font-variant-numeric: tabular-nums; overflow-wrap: anywhere; }
  `,
})
export class DashboardFiguresComponent {
  readonly documents = input.required<number | null>();
  readonly treatments = input.required<number | null>();
  readonly balance = input.required<string | null>();
  protected readonly money = formatMoney;
}
