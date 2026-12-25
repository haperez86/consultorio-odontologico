import { ChangeDetectionStrategy, Component, DestroyRef, inject, input, output, signal } from '@angular/core';
import { whileOpen } from '../../../core/navigation/while-open';
import { FormsModule } from '@angular/forms';
import { formatDateTime } from '../../../shared/util/format';
import { ClinicalRecordApi } from '../clinical-record.api';
import { ClinicalSummary } from '../clinical-record.models';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { clinicalError } from './clinical-errors';
import type { RecordTarget } from './clinical-record.page';
import { LastEncountersComponent } from './last-encounters.component';

/** Summary tab: latest encounters, figures that open their section, and then the administrative data with the permanent number. */
@Component({
  selector: 'sn-summary-section',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [StatusBadgeComponent, FormsModule, LastEncountersComponent],
  template: `
    <sn-last-encounters [summary]="summary()" [patientId]="patientId()" [canWrite]="canAssignNumber()" (navigate)="navigate.emit($event)" />
    <section class="sn-card sn-card--flat sn-section" aria-labelledby="summary-title">
      <h2 id="summary-title">Estado de la historia</h2>
      <dl class="facts">
        <div>
          <dt><button type="button" class="sn-btn sn-btn--text" (click)="navigate.emit({ section: 'diagnosticos' })">Diagnósticos activos</button></dt>
          <dd>{{ summary().counts.activeDiagnoses }}</dd>
        </div>
        <div>
          <dt><button type="button" class="sn-btn sn-btn--text" (click)="navigate.emit({ section: 'plan' })">Ítems de tratamiento abiertos</button></dt>
          <dd>{{ summary().counts.openTreatmentItems }}</dd>
        </div>
        <div>
          <dt><button type="button" class="sn-btn sn-btn--text" (click)="navigate.emit({ section: 'anamnesis' })">Anamnesis</button></dt>
          <dd>
            @if (summary().anamnesisVersion) { Versión {{ summary().anamnesisVersion }} }
            @else { <sn-status-badge label="Sin registrar" tone="warn" /> }
          </dd>
        </div>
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
      </dl>
      @if (!summary().recordNumber && assigning()) {
        <form (ngSubmit)="assign()" aria-labelledby="assign-title" data-testid="assign-number">
          <h3 id="assign-title">Asignar el número de historia clínica</h3>
          <fieldset class="sn-fieldset">
            <legend>Origen del número</legend>
            <label><input type="radio" name="mode" value="SEQUENCE" [ngModel]="mode()" (ngModelChange)="mode.set($event)" /> Siguiente número automático</label>
            <label><input type="radio" name="mode" value="PHYSICAL" [ngModel]="mode()" (ngModelChange)="mode.set($event)" /> El número de la historia física del consultorio</label>
          </fieldset>
          @if (mode() === 'PHYSICAL') {
            <label class="sn-field">
              <span>Número de la historia física</span>
              <input name="number" maxlength="30" autocomplete="off" [ngModel]="physical()" (ngModelChange)="physical.set($event)"
                aria-describedby="number-hint" />
              <small id="number-hint">Hasta 30 caracteres, sin espacios. El formato HC-000000 está reservado para la numeración automática.</small>
            </label>
          }
          <label class="sn-check">
            <input type="checkbox" name="confirm" [ngModel]="confirmed()" (ngModelChange)="confirmed.set($event)" />
            Entiendo que el número es permanente: no se podrá modificar ni borrar desde la aplicación.
          </label>
          @if (error(); as e) { <p class="sn-error" role="alert">{{ e }}</p> }
          <div class="sn-row-actions">
            <button type="submit" class="sn-btn sn-btn--gold" [disabled]="!ready() || saving()">Asignar número</button>
            <button type="button" class="sn-btn sn-btn--ghost" (click)="cancel()">Cancelar</button>
          </div>
        </form>
      }
    </section>
  `,
  styles: [`
    :host { display: grid; gap: 0 var(--sn-space-4); align-items: start; }
    @media (min-width: 1280px) { :host { grid-template-columns: minmax(0, 3fr) minmax(0, 2fr); } }
    .facts { margin: 0; }
    .facts > div { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 0 var(--sn-space-4); min-height: 48px; padding-block: var(--sn-space-1); border-top: 1px solid var(--sn-border); }
    .facts > div:first-child { border-top: 0; }
    .facts dd { display: flex; flex-wrap: wrap; align-items: center; gap: var(--sn-space-2); margin: 0; font-weight: 600; }
    .sn-btn--text { margin-inline: calc(-1 * var(--sn-space-2)); }
    /* Touch targets of at least 44 px on every viewport (radio rows, confirmation and buttons of the form). */
    form label:not(.sn-field) { display: flex; align-items: center; gap: var(--sn-space-2); min-height: 44px; }
    .sn-btn, form input:not([type=radio]):not([type=checkbox]) { min-height: 44px; }
  `],
})
export class SummarySectionComponent {
  private readonly destroyRef = inject(DestroyRef);
  private readonly api = inject(ClinicalRecordApi);

  readonly summary = input.required<ClinicalSummary>();
  readonly patientId = input<string>('');
  /** True when the signed-in user may write clinical information (the backend enforces it as well). */
  readonly canAssignNumber = input(false);
  readonly navigate = output<RecordTarget>();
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
      .pipe(whileOpen(this.destroyRef))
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
