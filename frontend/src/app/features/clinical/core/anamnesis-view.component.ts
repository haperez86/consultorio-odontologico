import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { Anamnesis } from '../clinical-record.models';

/** Read-only view of one anamnesis version, split into collapsible blocks. */
@Component({
  selector: 'sn-anamnesis-view',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (data(); as a) {
      <details class="sn-block" [attr.open]="expanded() ? '' : null">
        <summary>Motivo de consulta y enfermedad actual</summary>
        <div class="sn-block__body">
          <dl class="sn-dl">
            <div><dt>Motivo de consulta</dt><dd class="sn-prewrap">{{ a.chiefComplaint ?? '—' }}</dd></div>
            <div><dt>Enfermedad actual</dt><dd class="sn-prewrap">{{ a.currentIllness ?? '—' }}</dd></div>
          </dl>
        </div>
      </details>
      <details class="sn-block" [attr.open]="expanded() ? '' : null">
        <summary>Antecedentes</summary>
        <div class="sn-block__body">
          <dl class="sn-dl">
            <div><dt>Médicos</dt><dd class="sn-prewrap">{{ a.medicalHistory ?? '—' }}</dd></div>
            <div><dt>Quirúrgicos</dt><dd class="sn-prewrap">{{ a.surgicalHistory ?? '—' }}</dd></div>
            <div><dt>Familiares</dt><dd class="sn-prewrap">{{ a.familyHistory ?? '—' }}</dd></div>
            <div><dt>Odontológicos</dt><dd class="sn-prewrap">{{ a.dentalHistory ?? '—' }}</dd></div>
          </dl>
        </div>
      </details>
      <details class="sn-block" [attr.open]="expanded() ? '' : null">
        <summary>Hábitos, ocupación y condiciones</summary>
        <div class="sn-block__body">
          <dl class="sn-dl">
            <div><dt>Hábitos</dt><dd class="sn-prewrap">{{ a.habits ?? '—' }}</dd></div>
            <div><dt>Ocupación</dt><dd class="sn-prewrap">{{ a.occupation ?? '—' }}</dd></div>
            @if (a.pregnancyWeeks) {
              <div><dt>Semanas de embarazo</dt><dd>{{ a.pregnancyWeeks }}</dd></div>
            }
          </dl>
          <p class="sn-hint">Condiciones a vigilar</p>
          @if (a.conditions?.length) {
            <ul class="sn-chips">
              @for (c of a.conditions; track c) { <li class="sn-chip">{{ c }}</li> }
            </ul>
          } @else {
            <p class="sn-na">Sin condiciones registradas.</p>
          }
        </div>
      </details>
    }
  `,
})
export class AnamnesisViewComponent {
  readonly data = input.required<Anamnesis>();
  readonly expanded = input(false);
}
