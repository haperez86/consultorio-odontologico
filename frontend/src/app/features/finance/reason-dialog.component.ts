import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { SheetComponent } from '../../shared/ui/sheet.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';

let nextId = 0;

/** Diálogo mínimo para acciones financieras que exigen un motivo (reversión, liberación, etc.). */
@Component({
  selector: 'app-reason-dialog',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, SheetComponent, StickyActionsComponent],
  template: `
    <sn-sheet [heading]="heading()" (closed)="closed.emit()">
      @if (hint(); as text) {
        <p>{{ text }}</p>
      }
      @if (error(); as text) {
        <div class="sn-alert" role="alert">{{ text }}</div>
      }
      <form (submit)="$event.preventDefault(); submit()" novalidate>
        <div class="sn-field">
          <label [for]="id">{{ label() }}</label>
          <textarea [id]="id" [formControl]="reason" maxlength="300" rows="3"
            [attr.aria-invalid]="showError() ? 'true' : null"
            [attr.aria-describedby]="showError() ? id + '-error' : null"></textarea>
          @if (showError()) {
            <p class="sn-error" [id]="id + '-error'">Indica un motivo de al menos 5 caracteres.</p>
          }
        </div>
        <sn-sticky-actions>
          <button type="button" class="sn-btn sn-btn--ghost" (click)="closed.emit()">Cancelar</button>
          <button type="submit" class="sn-btn" [class.sn-btn--danger]="destructive()" [class.sn-btn--gold]="!destructive()" [disabled]="busy()">
            {{ busy() ? 'Procesando…' : confirmLabel() }}
          </button>
        </sn-sticky-actions>
      </form>
    </sn-sheet>
  `,
})
export class ReasonDialogComponent {
  readonly heading = input.required<string>();
  readonly label = input('Motivo');
  readonly confirmLabel = input('Confirmar');
  /** Anular o revertir se confirma en rojo; una acción que no destruye nada, en dorado. */
  readonly destructive = input(true);
  readonly hint = input<string | null>(null);
  readonly busy = input(false);
  readonly error = input<string | null>(null);
  readonly confirmed = output<string>();
  readonly closed = output<void>();

  protected readonly id = `fin-reason-${nextId++}`;
  protected readonly reason = new FormControl('', {
    nonNullable: true,
    validators: [Validators.required, Validators.minLength(5), Validators.maxLength(300)],
  });

  protected showError(): boolean {
    return this.reason.touched && this.reason.invalid;
  }

  protected submit(): void {
    this.reason.markAsTouched();
    const value = this.reason.value.trim();
    if (value.length < 5 || this.busy()) {
      return;
    }
    this.confirmed.emit(value);
  }
}
