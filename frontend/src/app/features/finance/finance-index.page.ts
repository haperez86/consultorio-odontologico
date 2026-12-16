import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { SessionService } from '../../core/auth/session.service';

/** Índice de Finanzas: accesos a la cuenta de un paciente, gastos, laboratorios y configuración, según los permisos de la sesión (solo UX). */
@Component({
  selector: 'app-finance-index-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink],
  template: `
    <div class="sn-page-head"><h1>Finanzas</h1></div>
    <section class="sn-card sn-card--flat sn-section" aria-labelledby="fin-idx-pat">
      <h2 id="fin-idx-pat">Cuenta de un paciente</h2>
      <p class="sn-hint">Busca al paciente y abre su ficha; desde allí entras a «Cuenta» para ver saldos, órdenes y pagos.</p>
      <div class="sn-row-actions">
        <a class="sn-btn sn-btn--gold" routerLink="/pacientes">Buscar paciente</a>
      </div>
    </section>
    @if (perms().expenses) {
      <section class="sn-card sn-card--flat sn-section" aria-labelledby="fin-idx-exp">
        <h2 id="fin-idx-exp">Gastos</h2>
        <p class="sn-hint">Gastos del consultorio con categoría, responsable y anulación con motivo.</p>
        <div class="sn-row-actions">
          <a class="sn-btn sn-btn--ghost" routerLink="/finanzas/gastos">Ver gastos</a>
        </div>
      </section>
    }
    @if (perms().labs) {
      <section class="sn-card sn-card--flat sn-section" aria-labelledby="fin-idx-lab">
        <h2 id="fin-idx-lab">Laboratorios</h2>
        <p class="sn-hint">Trabajos, costos y pagos a laboratorios, con el costo separado del dinero pagado.</p>
        <div class="sn-row-actions">
          <a class="sn-btn sn-btn--ghost" routerLink="/finanzas/laboratorios">Ver laboratorios</a>
        </div>
      </section>
    }
    @if (perms().reports) {
      <section class="sn-card sn-card--flat sn-section" aria-labelledby="fin-idx-rep">
        <h2 id="fin-idx-rep">Reportes</h2>
        <p class="sn-hint">Resumen del período, libro de caja, gastos, laboratorios, órdenes y cartera; con exportación a Excel según permiso.</p>
        <div class="sn-row-actions">
          <a class="sn-btn sn-btn--ghost" routerLink="/finanzas/reportes">Ver reportes</a>
        </div>
      </section>
    }
    @if (perms().config) {
      <section class="sn-card sn-card--flat sn-section" aria-labelledby="fin-idx-cfg">
        <h2 id="fin-idx-cfg">Configuración</h2>
        <p class="sn-hint">Medios de pago, categorías de servicio y categorías de gasto.</p>
        <div class="sn-row-actions">
          <a class="sn-btn sn-btn--ghost" routerLink="/finanzas/configuracion">Configuración financiera</a>
        </div>
      </section>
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
}
