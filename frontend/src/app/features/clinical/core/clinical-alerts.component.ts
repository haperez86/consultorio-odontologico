import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { IconComponent } from '../../../shared/ui/icon.component';
import { ClinicalSummary } from '../clinical-record.models';

/**
 * Banda de alertas de la historia (R5.3): un renglón por grupo, con todos los registros vigentes completos y cada alergia
 * con su reacción al lado. Nada se pliega ni se recorta: si no cabe, ocupa más renglones.
 * La presentación está pendiente de validación por el odontólogo antes de usarla con pacientes reales.
 */
@Component({
  selector: 'sn-clinical-alerts',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [IconComponent],
  template: `
    <section class="alerts" [class.alerts--empty]="calm()" aria-labelledby="alerts-title">
      <h2 id="alerts-title" class="alerts__title"><sn-icon name="alert" /> Alertas clínicas</h2>
      @if (stale()) {
        <p class="alerts__stale" role="alert">
          No se pudo actualizar la historia. Estas alertas pueden estar desactualizadas.
          <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" (click)="retry.emit()">Reintentar</button>
        </p>
      }
      <div class="group" data-alerts="allergies">
        @if (alerts().allergies.length > 0) {
          <h3>Alergias ({{ alerts().allergies.length }})</h3>
          <ul>
            @for (a of alerts().allergies; track a.id) {
              <li class="allergy">
                <strong>{{ a.substance }}</strong>
                @if (a.reaction) { &ngsp;<span>({{ a.reaction }})</span> }
                @if (a.endedAt) { &ngsp;<span>Finalizada</span> }
              </li>
            }
          </ul>
        } @else { <p>Sin alergias registradas</p> }
      </div>
      <div class="group" data-alerts="medications">
        @if (alerts().medications.length > 0) {
          <h3>Medicamentos ({{ alerts().medications.length }})</h3>
          <ul>
            @for (m of alerts().medications; track m.id) { <li>{{ m.name }}</li> }
          </ul>
        } @else { <p>Sin medicamentos registrados</p> }
      </div>
      <div class="group" data-alerts="conditions">
        @if (alerts().conditions.length > 0) {
          <h3>Condiciones ({{ alerts().conditions.length }})</h3>
          <ul>
            @for (c of alerts().conditions; track c) { <li>{{ c }}</li> }
          </ul>
        } @else { <p>Sin condiciones registradas</p> }
      </div>
      @if (!summary().anamnesisVersion) { <p class="alerts__note">Anamnesis sin registrar</p> }
    </section>
  `,
  styles: `
    :host { display: block; margin-bottom: var(--sn-space-4); }
    .alerts {
      display: grid; gap: var(--sn-space-1); padding: var(--sn-space-2) var(--sn-space-3);
      border: 1px solid var(--sn-warn); border-left-width: 6px; border-radius: var(--sn-radius);
      background: var(--sn-warn-bg); font-size: var(--sn-fs-md);
    }
    .alerts--empty { border-color: var(--sn-border-strong); background: var(--sn-surface); }
    h2, h3, p, ul { margin: 0; }
    h2 { font-size: var(--sn-fs-md); color: var(--sn-warn); }
    .alerts--empty h2 { color: var(--sn-text-muted); }
    h3 { font-size: var(--sn-fs-md); line-height: inherit; }
    /* Título y registros fluyen como texto: ocupan los renglones que necesiten, sin huecos. */
    .group { min-width: 0; line-height: 1.6; overflow-wrap: anywhere; }
    .group h3, .group ul { display: inline; }
    .group h3 { margin-right: var(--sn-space-2); }
    ul { padding: 0; list-style: none; }
    li { display: inline; }
    li:not(.allergy):not(:last-child)::after { content: ' · '; color: var(--sn-text-muted); }
    /* Cada alergia, con su reacción, es una pieza separada de las demás. */
    .allergy {
      display: inline-block; max-width: 100%; margin: 2px var(--sn-space-2) 2px 0; padding: 0 var(--sn-space-2); vertical-align: middle;
      border: 1px solid var(--sn-warn); border-radius: var(--sn-radius-sm); background: var(--sn-white);
    }
    .alerts__note { font-weight: 600; }
    .alerts__stale { color: var(--sn-danger); font-weight: 600; }
    .sn-btn { min-height: 44px; }
  `,
})
export class ClinicalAlertsComponent {
  readonly summary = input.required<ClinicalSummary>();
  /** La última actualización falló: lo que se ve puede no incluir lo recién guardado. */
  readonly stale = input(false);
  readonly retry = output<void>();

  protected readonly alerts = computed(() => this.summary().alerts);
  /** Tono neutro solo si hay anamnesis y ningún registro. */
  protected readonly calm = computed(() => {
    const a = this.alerts();
    return !!this.summary().anamnesisVersion && !this.stale() && a.allergies.length + a.medications.length + a.conditions.length === 0;
  });
}
