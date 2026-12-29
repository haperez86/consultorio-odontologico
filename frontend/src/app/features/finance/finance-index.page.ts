import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { SessionService } from '../../core/auth/session.service';
import { IconComponent } from '../../shared/ui/icon.component';

/** Índice de Finanzas: accesos a la cuenta de un paciente, gastos, laboratorios, reportes y configuración, según los permisos de la sesión (solo UX). */
@Component({
  selector: 'app-finance-index-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, IconComponent],
  template: `
    <div class="sn-page-head">
      <div class="sn-page-head__title">
        <h1>Finanzas</h1>
        <p class="sn-page-head__sub">{{ subtitle() }}</p>
      </div>
    </div>

    <section class="op op--main" aria-labelledby="fin-idx-pat">
      <span class="op__icon" aria-hidden="true"><sn-icon name="users" /></span>
      <div class="op__text">
        <h2 id="fin-idx-pat">Cuenta de un paciente</h2>
        <p>Busca al paciente y abre su ficha; desde allí entras a «Cuenta» para ver saldos, órdenes y pagos.</p>
      </div>
      <a class="sn-btn sn-btn--gold" routerLink="/pacientes">Buscar paciente</a>
    </section>

    <div class="ops">
      @if (perms().expenses) {
        <section class="op" aria-labelledby="fin-idx-exp">
          <span class="op__icon" aria-hidden="true"><sn-icon name="wallet" /></span>
          <div class="op__text">
            <h2 id="fin-idx-exp">Gastos</h2>
            <p>Gastos del consultorio con categoría, responsable y anulación con motivo.</p>
          </div>
          <a class="sn-btn sn-btn--ghost sn-btn--sm" routerLink="/finanzas/gastos">Ver gastos</a>
        </section>
      }
      @if (perms().labs) {
        <section class="op" aria-labelledby="fin-idx-lab">
          <span class="op__icon" aria-hidden="true"><sn-icon name="flask" /></span>
          <div class="op__text">
            <h2 id="fin-idx-lab">Laboratorios</h2>
            <p>Trabajos, costos y pagos a laboratorios, con el costo separado del dinero pagado.</p>
          </div>
          <a class="sn-btn sn-btn--ghost sn-btn--sm" routerLink="/finanzas/laboratorios">Ver laboratorios</a>
        </section>
      }
      @if (perms().reports) {
        <section class="op" aria-labelledby="fin-idx-rep">
          <span class="op__icon" aria-hidden="true"><sn-icon name="chart" /></span>
          <div class="op__text">
            <h2 id="fin-idx-rep">Reportes</h2>
            <p>Resumen del período, libro de caja, gastos, laboratorios, órdenes y cartera; con exportación a Excel según permiso.</p>
          </div>
          <a class="sn-btn sn-btn--ghost sn-btn--sm" routerLink="/finanzas/reportes">Ver reportes</a>
        </section>
      }
      @if (perms().config) {
        <section class="op" aria-labelledby="fin-idx-cfg">
          <span class="op__icon" aria-hidden="true"><sn-icon name="sliders" /></span>
          <div class="op__text">
            <h2 id="fin-idx-cfg">Configuración</h2>
            <p>Medios de pago, categorías de servicio y categorías de gasto.</p>
          </div>
          <a class="sn-btn sn-btn--ghost sn-btn--sm" routerLink="/finanzas/configuracion">Configuración financiera</a>
        </section>
      }
    </div>
  `,
  styles: `
    .ops { display: grid; gap: var(--sn-space-3); grid-template-columns: 1fr; }
    @media (min-width: 768px) { .ops { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--sn-space-4); } }
    /* Tres columnas solo cuando hay exactamente tres accesos (evita una fila con hueco). */
    @media (min-width: 1280px) { .ops:has(> :nth-child(3):last-child) { grid-template-columns: repeat(3, minmax(0, 1fr)); } }
    .op {
      display: grid; grid-template-columns: auto 1fr; grid-template-areas: 'icon text' 'action action';
      gap: var(--sn-space-3) var(--sn-space-3); align-content: start; align-items: start;
      padding: var(--sn-space-4); background: var(--sn-white); border: 1px solid var(--sn-border);
      border-radius: var(--sn-radius-lg); box-shadow: var(--sn-shadow-sm);
      transition: border-color 0.15s, box-shadow 0.15s;
    }
    .op:hover, .op:focus-within { border-color: var(--sn-gold); box-shadow: var(--sn-shadow-md); }
    .op__icon {
      grid-area: icon; display: grid; place-items: center; width: 2.25rem; height: 2.25rem;
      color: var(--sn-gold-dark); background: var(--sn-gold-soft); border-radius: var(--sn-radius);
    }
    .op__icon sn-icon { width: 1.25rem; height: 1.25rem; display: block; }
    .op__text { grid-area: text; min-width: 0; }
    .op h2 { margin: 0 0 var(--sn-space-1); font-size: var(--sn-fs-lg); }
    .op p { margin: 0; font-size: var(--sn-fs-md); color: var(--sn-text-muted); }
    .op .sn-btn { grid-area: action; justify-self: start; align-self: end; }
    .ops .op { grid-template-rows: auto 1fr; }
    .ops .op .sn-btn { margin-top: var(--sn-space-1); }
    /* Cuenta de un paciente: acción principal, una sola fila (sin tarjeta gigante). */
    .op--main { margin-bottom: var(--sn-space-4); border-left: 3px solid var(--sn-gold); }
    @media (min-width: 768px) {
      .op--main { grid-template-columns: auto 1fr auto; grid-template-areas: 'icon text action'; align-items: center; }
      .op--main .sn-btn { align-self: center; justify-self: end; }
    }
  `,
})
export class FinanceIndexPage {
  private readonly session = inject(SessionService);
  protected readonly perms = computed(() => {
    this.session.user();
    return {
      config: this.session.hasPermission('finance:config:manage'),
      expenses: this.session.hasPermission('finance:expense:read'),
      labs: this.session.hasPermission('finance:lab:read'),
      reports: this.session.hasPermission('finance:report:read'),
    };
  });
  /** Names only the areas this session can open. */
  protected readonly subtitle = computed(() => {
    const p = this.perms();
    const areas = ['Cuentas de pacientes', ...(p.expenses ? ['gastos'] : []), ...(p.labs ? ['laboratorios'] : []), ...(p.reports ? ['reportes'] : [])];
    const list = areas.length > 1 ? `${areas.slice(0, -1).join(', ')} y ${areas.at(-1)}` : areas[0];
    return `${list} del consultorio.`;
  });
}
