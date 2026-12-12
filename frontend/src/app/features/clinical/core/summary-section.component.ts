import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { formatDateTime } from '../../../shared/util/format';
import { ClinicalSummary } from '../clinical-record.models';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';

/** Summary tab: key figures of the record and a shortcut to the open encounter. */
@Component({
  selector: 'sn-summary-section',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [StatusBadgeComponent],
  template: `
    <section class="sn-card sn-card--flat sn-section" aria-labelledby="summary-title">
      <h2 id="summary-title">Resumen de la historia</h2>
      @if (summary().openEncounter; as oe) {
        <div class="sn-notice" role="status">
          <strong>Atención en curso</strong> desde {{ formatDateTime(oe.startedAt) }} ({{ oe.professional.displayName }}).
          <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" (click)="goEncounters.emit()">Ir a la atención</button>
        </div>
      }
      <dl class="sn-dl">
        <div><dt>Historia abierta</dt><dd>{{ formatDateTime(summary().openedAt) }}</dd></div>
        <div>
          <dt>Anamnesis</dt>
          <dd>
            @if (summary().anamnesisVersion) { Versión {{ summary().anamnesisVersion }} }
            @else { <sn-status-badge label="Sin registrar" tone="warn" /> }
          </dd>
        </div>
        <div><dt>Última atención</dt><dd>{{ summary().lastEncounterAt ? formatDateTime(summary().lastEncounterAt) : 'Aún no hay atenciones' }}</dd></div>
        <div><dt>Atenciones</dt><dd>{{ summary().counts.encounters }}</dd></div>
        <div><dt>Diagnósticos activos</dt><dd>{{ summary().counts.activeDiagnoses }}</dd></div>
        <div><dt>Ítems de tratamiento abiertos</dt><dd>{{ summary().counts.openTreatmentItems }}</dd></div>
      </dl>
    </section>
  `,
})
export class SummarySectionComponent {
  readonly summary = input.required<ClinicalSummary>();
  readonly goEncounters = output<void>();
  protected readonly formatDateTime = formatDateTime;
}
