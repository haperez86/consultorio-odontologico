import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, input, output, signal } from '@angular/core';
import { whileOpen } from '../../core/navigation/while-open';
import { SheetComponent } from '../../shared/ui/sheet.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';
import { errorMessage } from '../../shared/util/http-errors';
import { centsToString, compareMoney, formatMoney, isPositiveAmount, sumCents, toApiAmount, toCents } from '../../shared/util/money';
import { FinanceApi, errorCode } from './finance-api.service';
import { OrderSummary, PaymentView } from './finance.models';

/**
 * Aplicar saldo a favor (RF-102): asigna dinero ya recibido y sin aplicar de un pago a órdenes con saldo.
 * `POST /api/finance/payments/{id}/allocations`. El servidor valida sobreasignación (`OVERPAYMENT`) y
 * `PAYMENT_UNAPPLIED_EXCEEDED`; aquí solo se guía al usuario con enteros (centavos).
 */
@Component({
  selector: 'app-credit-form',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [SheetComponent, StickyActionsComponent],
  styleUrl: './finance.shared.scss',
  template: `
    <sn-sheet [heading]="'Aplicar saldo a favor de ' + payment().number" (closed)="closed.emit()">
      <p>
        Dinero sin aplicar de este pago: <strong data-test="credit-available">{{ formatMoney(payment().unapplied) }}</strong>.
        Elige a qué órdenes se asigna; el resto seguirá como saldo a favor.
      </p>
      @if (error(); as text) {
        <div class="sn-alert" role="alert">{{ text }}</div>
      }
      <form (submit)="$event.preventDefault(); submit()" novalidate>
        @if (openOrders().length === 0) {
          <p class="sn-hint">El paciente no tiene órdenes con saldo pendiente.</p>
        }
        @for (o of openOrders(); track o.id) {
          <div class="sn-field fin-alloc">
            <label [for]="'cr-' + o.id">{{ o.number }} · pendiente {{ formatMoney(o.outstandingAmount) }}</label>
            <div class="fin-alloc__row">
              <input [id]="'cr-' + o.id" type="text" inputmode="decimal" autocomplete="off" placeholder="0"
                [value]="alloc()[o.id] ?? ''" (input)="setAlloc(o.id, $any($event.target).value)"
                [attr.aria-invalid]="rowError(o) ? 'true' : null" [attr.aria-describedby]="rowError(o) ? 'cr-err-' + o.id : null" />
              <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" (click)="fill(o)">Asignar lo que falta</button>
            </div>
            @if (rowError(o); as msg) {
              <p class="sn-error" [id]="'cr-err-' + o.id">{{ msg }}</p>
            }
          </div>
        }
        @if (overAllocated()) {
          <p class="sn-error" role="alert" data-test="credit-over">La suma asignada supera el dinero sin aplicar del pago.</p>
        }
        <sn-sticky-actions>
          <button type="button" class="sn-btn sn-btn--ghost" (click)="closed.emit()">Cancelar</button>
          <button type="submit" class="sn-btn sn-btn--gold" [disabled]="!canSubmit()">{{ saving() ? 'Aplicando…' : 'Aplicar saldo a favor' }}</button>
        </sn-sticky-actions>
      </form>
    </sn-sheet>
  `,
})
export class CreditFormComponent {
  private readonly destroyRef = inject(DestroyRef);
  private readonly api = inject(FinanceApi);

  readonly payment = input.required<PaymentView>();
  readonly orders = input.required<OrderSummary[]>();
  readonly saved = output<void>();
  readonly closed = output<void>();

  protected readonly formatMoney = formatMoney;
  protected readonly alloc = signal<Record<string, string>>({});
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly openOrders = computed(() =>
    this.orders().filter((o) => o.status !== 'CANCELADA' && compareMoney(o.outstandingAmount, '0') > 0),
  );
  private readonly total = computed(() => sumCents(Object.values(this.alloc())));
  protected readonly overAllocated = computed(() => this.total() > (toCents(this.payment().unapplied) ?? 0n));
  private readonly entries = computed(() =>
    Object.entries(this.alloc())
      .map(([orderId, amount]) => ({ orderId, amount: toApiAmount(amount) }))
      .filter((a): a is { orderId: string; amount: string } => a.amount !== null && isPositiveAmount(a.amount)),
  );

  protected setAlloc(orderId: string, value: string): void {
    this.alloc.update((a) => ({ ...a, [orderId]: value }));
  }

  /** Asigna a la orden lo que queda del pago, sin exceder su saldo (solo UX). */
  protected fill(order: OrderSummary): void {
    const others = sumCents(Object.entries(this.alloc()).filter(([id]) => id !== order.id).map(([, v]) => v));
    let value = (toCents(this.payment().unapplied) ?? 0n) - others;
    const outstanding = toCents(order.outstandingAmount) ?? 0n;
    if (value > outstanding) {
      value = outstanding;
    }
    if (value > 0n) {
      this.setAlloc(order.id, centsToString(value));
    }
  }

  protected rowError(order: OrderSummary): string | null {
    const value = this.alloc()[order.id];
    if (!value || toCents(value) === 0n) {
      return null;
    }
    if (!isPositiveAmount(value)) {
      return 'Indica un valor mayor que cero.';
    }
    return compareMoney(value, order.outstandingAmount) > 0 ? 'Supera el saldo pendiente de la orden.' : null;
  }

  protected canSubmit(): boolean {
    return (
      this.entries().length > 0 &&
      !this.overAllocated() &&
      !this.openOrders().some((o) => this.rowError(o) !== null) &&
      !this.saving()
    );
  }

  protected submit(): void {
    if (!this.canSubmit()) {
      return;
    }
    this.saving.set(true);
    this.error.set(null);
    this.api.applyCredit(this.payment().id, this.entries()).pipe(whileOpen(this.destroyRef)).subscribe({
      next: () => {
        this.saving.set(false);
        this.saved.emit();
      },
      error: (e) => {
        this.saving.set(false);
        const code = errorCode(e);
        this.error.set(
          code === 'OVERPAYMENT' || code === 'PAYMENT_UNAPPLIED_EXCEEDED' || code === 'ORDER_FINAL' || code === 'PAYMENT_REVERSED'
            ? errorMessage(e, 'La cuenta cambió. Cierra el formulario, revisa los saldos e inténtalo de nuevo.')
            : errorMessage(e, 'No se pudo aplicar el saldo a favor.'),
        );
      },
    });
  }
}
