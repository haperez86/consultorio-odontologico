import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, input, output, signal } from '@angular/core';
import { whileOpen } from '../../core/navigation/while-open';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { SheetComponent } from '../../shared/ui/sheet.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';
import { errorMessage } from '../../shared/util/http-errors';
import { compareMoney, formatMoney, isPositiveAmount, toApiAmount } from '../../shared/util/money';
import { FinanceApi } from './finance-api.service';
import { PaymentMethod, PaymentView } from './finance.models';

/** Devolución de dinero NO aplicado de un pago (RF-103). Para devolver dinero aplicado primero se libera la asignación. */
@Component({
  selector: 'app-refund-form',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, SheetComponent, StickyActionsComponent],
  template: `
    <sn-sheet [heading]="'Devolución del pago ' + payment().number" (closed)="closed.emit()">
      <p>Solo se puede devolver dinero no aplicado a órdenes. Disponible: <strong>{{ formatMoney(payment().unapplied) }}</strong>.</p>
      @if (error(); as text) {
        <div class="sn-alert" role="alert">{{ text }}</div>
      }
      <form [formGroup]="form" (ngSubmit)="submit()" novalidate>
        <div class="sn-field">
          <label for="ref-amount">Valor a devolver (COP)</label>
          <input id="ref-amount" type="text" inputmode="decimal" autocomplete="off" formControlName="amount"
            [attr.aria-invalid]="amountError() ? 'true' : null" [attr.aria-describedby]="amountError() ? 'ref-amount-error' : null" />
          @if (amountError(); as msg) { <p class="sn-error" id="ref-amount-error">{{ msg }}</p> }
        </div>
        <div class="sn-field">
          <label for="ref-method">Medio de devolución</label>
          <select id="ref-method" formControlName="methodId">
            <option value="">Selecciona…</option>
            @for (m of activeMethods(); track m.id) { <option [value]="m.id">{{ m.label }}</option> }
          </select>
        </div>
        <div class="sn-field">
          <label for="ref-ref">Referencia (opcional)</label>
          <input id="ref-ref" type="text" formControlName="reference" maxlength="80" autocomplete="off" />
        </div>
        <div class="sn-field">
          <label for="ref-reason">Motivo</label>
          <textarea id="ref-reason" formControlName="reason" maxlength="300" rows="3"
            [attr.aria-invalid]="reasonInvalid() ? 'true' : null"></textarea>
          @if (reasonInvalid()) { <p class="sn-error">Indica un motivo de al menos 5 caracteres.</p> }
        </div>
        <sn-sticky-actions>
          <button type="button" class="sn-btn sn-btn--ghost" (click)="closed.emit()">Cancelar</button>
          <button type="submit" class="sn-btn sn-btn--gold" [disabled]="saving()">{{ saving() ? 'Registrando…' : 'Registrar devolución' }}</button>
        </sn-sticky-actions>
      </form>
    </sn-sheet>
  `,
})
export class RefundFormComponent {
  private readonly destroyRef = inject(DestroyRef);
  private readonly api = inject(FinanceApi);
  private readonly fb = inject(FormBuilder);

  readonly payment = input.required<PaymentView>();
  readonly methods = input.required<PaymentMethod[]>();
  readonly saved = output<void>();
  readonly closed = output<void>();

  protected readonly formatMoney = formatMoney;
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly submitted = signal(false);
  protected readonly activeMethods = computed(() => this.methods().filter((m) => m.active));

  protected readonly form = this.fb.group({
    amount: this.fb.nonNullable.control('', [Validators.required]),
    methodId: this.fb.nonNullable.control('', [Validators.required]),
    reference: this.fb.nonNullable.control('', [Validators.maxLength(80)]),
    reason: this.fb.nonNullable.control('', [Validators.required, Validators.minLength(5), Validators.maxLength(300)]),
  });

  protected amountError(): string | null {
    const v = this.form.controls.amount.value;
    if (!this.submitted() && v === '') {
      return null;
    }
    if (!isPositiveAmount(v)) {
      return 'Indica un valor mayor que cero.';
    }
    return compareMoney(v, this.payment().unapplied) > 0 ? 'Supera el dinero no aplicado de este pago.' : null;
  }

  protected reasonInvalid(): boolean {
    return this.submitted() && (this.form.controls.reason.value.trim().length < 5);
  }

  protected submit(): void {
    this.submitted.set(true);
    const v = this.form.getRawValue();
    if (this.amountError() || !v.methodId || v.reason.trim().length < 5 || this.saving()) {
      return;
    }
    this.saving.set(true);
    this.error.set(null);
    this.api
      .refund({
        paymentId: this.payment().id,
        amount: toApiAmount(v.amount) as string,
        methodId: v.methodId,
        reference: v.reference.trim() || null,
        reason: v.reason.trim(),
      })
      .pipe(whileOpen(this.destroyRef))
      .subscribe({
        next: () => {
          this.saving.set(false);
          this.saved.emit();
        },
        error: (e) => {
          this.saving.set(false);
          this.error.set(errorMessage(e, 'No se pudo registrar la devolución.'));
        },
      });
  }
}
