import { ChangeDetectionStrategy, Component, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { formatDateTime } from '../../../shared/util/format';
import { ClinicalRecordApi } from '../clinical-record.api';
import { ClinicalSummary } from '../clinical-record.models';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { clinicalError } from './clinical-errors';

/** Summary tab: key figures of the record, its permanent number and a shortcut to the open encounter. */
@Component({
  selector: 'sn-summary-section',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [StatusBadgeComponent, FormsModule],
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
        <div>
          <dt>N.º de historia clínica</dt>
          <dd data-testid="record-number">
            @if (summary().recordNumber; as n) {
              <strong>{{ n }}</strong>
              <sn-status-badge [label]="summary().recordNumberSource === 'PHYSICAL' ? 'De la historia física' : 'Automático'" tone="muted" />
            } @else {
              <sn-status-badge label="Sin número asignado" tone="warn" />
              @if (canAssignNumber()) {
                <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" (click)="startAssign()" [attr.aria-expanded]="assigning()">Asignar número…</button>
              }
            }
          </dd>
        </div>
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
      @if (!summary().recordNumber && assigning()) {
        <form class="sn-form" (ngSubmit)="assign()" aria-labelledby="assign-title" data-testid="assign-number">
          <h3 id="assign-title">Asignar el número de historia clínica</h3>
          <fieldset class="sn-fieldset">
            <legend>Origen del número</legend>
            <label><input type="radio" name="mode" value="SEQUENCE" [ngModel]="mode()" (ngModelChange)="mode.set($event)" /> Siguiente número automático</label>
            <label><input type="radio" name="mode" value="PHYSICAL" [ngModel]="mode()" (ngModelChange)="mode.set($event)" /> El número de la historia física del consultorio</label>
          </fieldset>
          @if (mode() === 'PHYSICAL') {
            <label class="sn-field">
              <span>Número de la historia física</span>
              <input class="sn-input" name="number" maxlength="30" autocomplete="off" [ngModel]="physical()" (ngModelChange)="physical.set($event)"
                aria-describedby="number-hint" />
              <small id="number-hint">Hasta 30 caracteres, sin espacios. El formato HC-000000 está reservado para la numeración automática.</small>
            </label>
          }
          <label class="sn-check">
            <input type="checkbox" name="confirm" [ngModel]="confirmed()" (ngModelChange)="confirmed.set($event)" />
            Entiendo que el número es permanente: no se podrá modificar ni borrar desde la aplicación.
          </label>
          @if (error(); as e) { <p class="sn-error" role="alert">{{ e }}</p> }
          <div class="sn-actions">
            <button type="submit" class="sn-btn sn-btn--primary" [disabled]="!ready() || saving()">Asignar número</button>
            <button type="button" class="sn-btn sn-btn--ghost" (click)="cancel()">Cancelar</button>
          </div>
        </form>
      }
    </section>
  `,
  styles: [`
    /* Touch targets of at least 44 px on every viewport (radio rows, confirmation and buttons of the form). */
    form label:not(.sn-field) { display: flex; align-items: center; gap: var(--sn-space-2); min-height: 44px; }
    .sn-btn, form input:not([type=radio]):not([type=checkbox]) { min-height: 44px; }
  `],
})
export class SummarySectionComponent {
  private readonly api = inject(ClinicalRecordApi);

  readonly summary = input.required<ClinicalSummary>();
  readonly patientId = input<string>('');
  /** True when the signed-in user may write clinical information (the backend enforces it as well). */
  readonly canAssignNumber = input(false);
  readonly goEncounters = output<void>();
  readonly numberAssigned = output<ClinicalSummary>();

  protected readonly assigning = signal(false);
  protected readonly mode = signal<'SEQUENCE' | 'PHYSICAL'>('SEQUENCE');
  protected readonly physical = signal('');
  protected readonly confirmed = signal(false);
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly formatDateTime = formatDateTime;

  protected startAssign(): void {
    this.assigning.set(true);
    this.confirmed.set(false);
    this.error.set(null);
  }

  protected cancel(): void {
    this.assigning.set(false);
    this.confirmed.set(false);
    this.physical.set('');
    this.error.set(null);
  }

  /** The confirmation is explicit and a physical number needs a value without spaces; the backend validates it again. */
  protected ready(): boolean {
    if (!this.confirmed()) {
      return false;
    }
    return this.mode() === 'SEQUENCE' || /^\S{1,30}$/.test(this.physical());
  }

  protected assign(): void {
    if (!this.ready() || this.saving()) {
      return;
    }
    this.saving.set(true);
    this.error.set(null);
    this.api
      .assignNumber(this.patientId(), this.mode(), this.mode() === 'PHYSICAL' ? this.physical() : null, this.confirmed())
      .subscribe({
        next: (s) => {
          this.saving.set(false);
          this.assigning.set(false);
          this.numberAssigned.emit(s);
        },
        error: (e) => {
          this.saving.set(false);
          this.error.set(clinicalError(e, 'No se pudo asignar el número de historia clínica.'));
        },
      });
  }
}
