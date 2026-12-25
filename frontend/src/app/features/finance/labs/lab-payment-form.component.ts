import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, input, output, signal } from '@angular/core';
import { whileOpen } from '../../../core/navigation/while-open';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { errorMessage } from '../../../shared/util/http-errors';
import { centsToString, compareMoney, formatMoney, isPositiveAmount, sumCents, toApiAmount, toCents } from '../../../shared/util/money';
import { FinanceApi } from '../finance-api.service';
import { CreateLabPaymentRequest, LabOrderView } from '../finance-costs.models';
import { PaymentMethod } from '../finance.models';
import { todayInClinic } from '../payment-form.component';

/**
 * Registrar pago a un laboratorio (RF-114, RF-115). Un pago puede repartirse entre varios trabajos y quedar parcialmente
 * sin asignar. Es dinero entregado al laboratorio: distinto del costo de los trabajos (S4). La clave de idempotencia se
 * genera al abrir y se reutiliza en reintentos del mismo envío. El servidor decide la sobreasignación.
 */
@Component({
  selector: 'app-lab-payment-form',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, SheetComponent, StickyActionsComponent],
  styleUrl: '../finance.shared.scss',
  template: `
    <sn-sheet heading="Registrar pago al laboratorio" (closed)="closed.emit()">
      @if (activeMethods().length === 0) {
        <div class="sn-notice" role="alert">No hay medios de pago configurados, por eso no es posible registrar pagos.</div>
      }
      @if (error(); as text) {
        <div class="sn-alert" role="alert">{{ text }}</div>
      }
      <form [formGroup]="form" (ngSubmit)="submit()" novalidate>
        <div class="sn-form-grid">
          <div class="sn-field">
            <label for="lp-amount">Valor pagado (COP)</label>
            <input id="lp-amount" type="text" inputmode="decimal" autocomplete="off" formControlName="amount"
              (input)="amountText.set($any($event.target).value)"
              [attr.aria-invalid]="amountText() !== '' && !amountValid() ? 'true' : null" />
            @if (amountText() !== '' && !amountValid()) {
              <p class="sn-error">Indica un valor mayor que cero, con hasta 2 decimales.</p>
            } @else {
              <p class="sn-hint">Es dinero entregado al laboratorio, no el costo de los trabajos.</p>
            }
          </div>
          <div class="sn-field">
            <label for="lp-date">Fecha del pago</label>
            <input id="lp-date" type="date" formControlName="paidAt" [max]="today" />
          </div>
          <div class="sn-field">
            <label for="lp-method">Medio de pago</label>
            <select id="lp-method" formControlName="methodId" (change)="methodId.set($any($event.target).value)">
              <option value="">Selecciona…</option>
              @for (m of activeMethods(); track m.id) { <option [value]="m.id">{{ m.label }}</option> }
            </select>
          </div>
          <div class="sn-field">
            <label for="lp-ref">Referencia{{ needsReference() ? '' : ' (opcional)' }}</label>
            <input id="lp-ref" type="text" formControlName="reference" maxlength="80" autocomplete="off"
              [attr.aria-invalid]="referenceMissing() ? 'true' : null" />
            @if (referenceMissing()) { <p class="sn-error">Este medio de pago exige una referencia.</p> }
          </div>
        </div>
        <fieldset class="sn-fieldset">
          <legend>Distribución entre trabajos</legend>
          @if (openOrders().length === 0) {
            <p class="sn-hint">No hay trabajos con saldo pendiente. El pago quedaría sin asignar.</p>
          }
          @for (o of openOrders(); track o.id) {
            <div class="sn-field fin-alloc">
              <label [for]="'lp-' + o.id">{{ o.workOrderNumber ?? 'Trabajo' }} · pendiente {{ formatMoney(o.outstanding) }}</label>
              <div class="fin-alloc__row">
                <input [id]="'lp-' + o.id" type="text" inputmode="decimal" autocomplete="off" placeholder="0"
                  [value]="alloc()[o.id] ?? ''" (input)="setAlloc(o.id, $any($event.target).value)"
                  [attr.aria-invalid]="allocError(o) ? 'true' : null" />
                <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" (click)="fill(o)">Asignar lo que falta</button>
              </div>
              @if (allocError(o); as msg) { <p class="sn-error">{{ msg }}</p> }
            </div>
          }
          @if (overAllocated()) {
            <p class="sn-error" role="alert" data-test="lp-over">La suma asignada supera el valor del pago.</p>
          } @else if (amountValid() && hasUnallocated()) {
            <p class="sn-hint" data-test="lp-unallocated">Quedan {{ unallocatedText() }} sin asignar a trabajos.</p>
          }
        </fieldset>
        <sn-sticky-actions>
          <button type="button" class="sn-btn sn-btn--ghost" (click)="closed.emit()">Cancelar</button>
          <button type="submit" class="sn-btn sn-btn--gold" [disabled]="!canSubmit()">{{ saving() ? 'Registrando…' : 'Registrar pago' }}</button>
        </sn-sticky-actions>
      </form>
    </sn-sheet>
  `,
})
export class LabPaymentFormComponent {
  private readonly destroyRef = inject(DestroyRef);
  private readonly api = inject(FinanceApi);
  private readonly fb = inject(FormBuilder);

  readonly laboratoryId = input.required<string>();
  readonly orders = input.required<LabOrderView[]>();
  readonly methods = input.required<PaymentMethod[]>();
  readonly saved = output<void>();
  readonly closed = output<void>();

  protected readonly formatMoney = formatMoney;
  protected readonly today = todayInClinic();
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly alloc = signal<Record<string, string>>({});
  protected readonly amountText = signal('');
  protected readonly methodId = signal('');
  private readonly idempotencyKey = crypto.randomUUID();

  protected readonly form = this.fb.nonNullable.group({
    amount: ['', [Validators.required]],
    paidAt: [this.today, [Validators.required]],
    methodId: ['', [Validators.required]],
    reference: ['', [Validators.maxLength(80)]],
  });

  protected readonly activeMethods = computed(() => this.methods().filter((m) => m.active));
  protected readonly openOrders = computed(() => this.orders().filter((o) => compareMoney(o.outstanding, '0') > 0));
  protected readonly amountValid = computed(() => isPositiveAmount(this.amountText()));
  private readonly allocated = computed(() => sumCents(Object.values(this.alloc())));
  protected readonly overAllocated = computed(() => {
    const total = toCents(this.amountText());
    return total !== null && this.allocated() > total;
  });
  protected readonly unallocated = computed(() => (toCents(this.amountText()) ?? 0n) - this.allocated());
  protected readonly hasUnallocated = computed(() => this.unallocated() > 0n);
  protected readonly unallocatedText = computed(() => formatMoney(centsToString(this.unallocated())));

  protected setAlloc(orderId: string, value: string): void {
    this.alloc.update((a) => ({ ...a, [orderId]: value }));
  }

  protected fill(order: LabOrderView): void {
    const others = sumCents(Object.entries(this.alloc()).filter(([id]) => id !== order.id).map(([, v]) => v));
    let value = (toCents(this.amountText()) ?? 0n) - others;
    const outstanding = toCents(order.outstanding) ?? 0n;
    if (value > outstanding) {
      value = outstanding;
    }
    if (value > 0n) {
      this.setAlloc(order.id, centsToString(value));
    }
  }

  protected allocError(order: LabOrderView): string | null {
    const value = this.alloc()[order.id];
    if (!value || toCents(value) === 0n) {
      return null;
    }
    if (!isPositiveAmount(value)) {
      return 'Indica un valor mayor que cero.';
    }
    return compareMoney(value, order.outstanding) > 0 ? 'Supera el saldo pendiente del trabajo.' : null;
  }

  protected needsReference(): boolean {
    return this.activeMethods().find((m) => m.id === this.methodId())?.requiresReference === true;
  }

  protected referenceMissing(): boolean {
    return this.needsReference() && this.form.controls.reference.value.trim() === '';
  }

  protected canSubmit(): boolean {
    return (
      this.activeMethods().length > 0 &&
      this.amountValid() &&
      this.methodId() !== '' &&
      !this.overAllocated() &&
      !this.openOrders().some((o) => this.allocError(o) !== null) &&
      !this.referenceMissing() &&
      !this.saving()
    );
  }

  protected submit(): void {
    this.form.markAllAsTouched();
    if (!this.canSubmit()) {
      return;
    }
    const v = this.form.getRawValue();
    const body: CreateLabPaymentRequest = {
      laboratoryId: this.laboratoryId(),
      amount: toApiAmount(this.amountText()) as string,
      methodId: this.methodId(),
      reference: v.reference.trim() || null,
      allocations: Object.entries(this.alloc())
        .map(([labOrderId, amount]) => ({ labOrderId, amount: toApiAmount(amount) }))
        .filter((a): a is { labOrderId: string; amount: string } => a.amount !== null && isPositiveAmount(a.amount)),
      idempotencyKey: this.idempotencyKey,
    };
    if (v.paidAt && v.paidAt !== this.today) {
      body.paidAt = new Date(`${v.paidAt}T12:00:00-05:00`).toISOString();
    }
    this.saving.set(true);
    this.error.set(null);
    this.api.createLabPayment(body).pipe(whileOpen(this.destroyRef)).subscribe({
      next: () => {
        this.saving.set(false);
        this.saved.emit();
      },
      error: (e) => {
        this.saving.set(false);
        this.error.set(errorMessage(e, 'No se pudo registrar el pago al laboratorio.'));
      },
    });
  }
}
