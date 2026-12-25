import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { whileOpen } from '../../core/navigation/while-open';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { SheetComponent } from '../../shared/ui/sheet.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';
import { errorMessage } from '../../shared/util/http-errors';
import { centsToString, compareMoney, formatMoney, isPositiveAmount, sumCents, toApiAmount, toCents } from '../../shared/util/money';
import { FinanceApi, errorCode } from './finance-api.service';
import { CreatePaymentRequest, OrderSummary, PaymentMethod, PayerType } from './finance.models';

/** Fecha de hoy (yyyy-MM-dd) en la zona del consultorio. */
export function todayInClinic(now = new Date()): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'America/Bogota' }).format(now);
}

/**
 * Registrar abono (RF-099…107). El importe se valida con enteros (centavos); el servidor decide saldos,
 * sobreasignación y duplicados. La clave de idempotencia se genera al abrir el formulario y se reutiliza en
 * los reintentos del mismo envío, así un doble clic o un reintento de red no crea un segundo pago.
 */
@Component({
  selector: 'app-payment-form',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, RouterLink, SheetComponent, StickyActionsComponent],
  templateUrl: './payment-form.component.html',
  styleUrl: './finance.shared.scss',
})
export class PaymentFormComponent implements OnInit {
  private readonly destroyRef = inject(DestroyRef);
  private readonly api = inject(FinanceApi);
  private readonly fb = inject(FormBuilder);

  readonly patientId = input.required<string>();
  readonly orders = input.required<OrderSummary[]>();
  readonly methods = input.required<PaymentMethod[]>();
  readonly canConfigure = input(false);
  readonly preselectOrderId = input<string | null>(null);
  readonly saved = output<void>();
  readonly closed = output<void>();

  protected readonly formatMoney = formatMoney;
  protected readonly today = todayInClinic();
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly duplicateWarning = signal<string | null>(null);
  protected readonly alloc = signal<Record<string, string>>({});
  protected readonly amountText = signal('');
  protected readonly payerType = signal<PayerType>('PATIENT');
  protected readonly methodId = signal('');
  private idempotencyKey = crypto.randomUUID();

  protected readonly activeMethods = computed(() => this.methods().filter((m) => m.active));
  protected readonly openOrders = computed(() =>
    this.orders().filter((o) => o.status !== 'CANCELADA' && compareMoney(o.outstandingAmount, '0') > 0),
  );
  protected readonly selectedMethod = computed(() => this.activeMethods().find((m) => m.id === this.methodId()) ?? null);

  protected readonly form = this.fb.group({
    amount: this.fb.nonNullable.control('', [Validators.required]),
    paidAt: this.fb.nonNullable.control(this.today, [Validators.required]),
    methodId: this.fb.nonNullable.control('', [Validators.required]),
    reference: this.fb.nonNullable.control('', [Validators.maxLength(80)]),
    payerType: this.fb.nonNullable.control<PayerType>('PATIENT'),
    payerName: this.fb.nonNullable.control('', [Validators.maxLength(120)]),
    payerDocument: this.fb.nonNullable.control('', [Validators.maxLength(40)]),
    payerRelationship: this.fb.nonNullable.control('', [Validators.maxLength(60)]),
    note: this.fb.nonNullable.control('', [Validators.maxLength(300)]),
  });

  protected readonly amountCents = computed(() => toCents(this.amountText()));
  protected readonly allocatedCents = computed(() => sumCents(Object.values(this.alloc())));
  protected readonly amountValid = computed(() => isPositiveAmount(this.amountText()));
  protected readonly overAllocated = computed(() => {
    const total = this.amountCents();
    return total !== null && this.allocatedCents() > total;
  });
  protected readonly unallocatedCents = computed(() => {
    const total = this.amountCents();
    return total === null ? 0n : total - this.allocatedCents();
  });
  protected readonly hasUnallocated = computed(() => this.unallocatedCents() > 0n);
  protected readonly unallocatedText = computed(() => formatMoney(centsToString(this.unallocatedCents())));

  ngOnInit(): void {
    const pre = this.preselectOrderId();
    if (pre) {
      this.alloc.set({ [pre]: '' });
    }
  }

  protected setAmount(value: string): void {
    this.amountText.set(value);
  }

  protected setMethod(value: string): void {
    this.methodId.set(value);
  }

  protected setPayerType(value: string): void {
    this.payerType.set(value as PayerType);
  }

  protected setAlloc(orderId: string, value: string): void {
    this.alloc.update((a) => ({ ...a, [orderId]: value }));
  }

  /** Asigna a la orden lo que falta por distribuir del pago, sin exceder su saldo (solo UX). */
  protected fillOrder(order: OrderSummary): void {
    const total = this.amountCents() ?? 0n;
    const others = sumCents(Object.entries(this.alloc()).filter(([id]) => id !== order.id).map(([, v]) => v));
    const outstanding = toCents(order.outstandingAmount) ?? 0n;
    let value = total - others;
    if (value > outstanding) {
      value = outstanding;
    }
    if (value <= 0n) {
      return;
    }
    const text = centsToString(value);
    this.setAlloc(order.id, text);
  }

  protected allocError(order: OrderSummary): string | null {
    const value = this.alloc()[order.id];
    if (!value || toCents(value) === 0n) {
      return null;
    }
    if (!isPositiveAmount(value)) {
      return 'Indica un valor mayor que cero.';
    }
    return compareMoney(value, order.outstandingAmount) > 0 ? 'Supera el saldo pendiente de la orden.' : null;
  }

  protected readonly hasAllocError = computed(() => this.openOrders().some((o) => this.allocError(o) !== null));

  protected needsReference(): boolean {
    return this.selectedMethod()?.requiresReference === true;
  }

  protected referenceMissing(): boolean {
    return this.needsReference() && this.form.controls.reference.value.trim() === '';
  }

  protected payerNameMissing(): boolean {
    return this.payerType() === 'OTHER' && this.form.controls.payerName.value.trim() === '';
  }

  protected canSubmit(): boolean {
    return (
      this.activeMethods().length > 0 &&
      this.amountValid() &&
      this.methodId() !== '' &&
      !this.overAllocated() &&
      !this.hasAllocError() &&
      !this.referenceMissing() &&
      !this.payerNameMissing() &&
      !this.saving()
    );
  }

  protected submit(confirmDuplicate = false): void {
    this.form.markAllAsTouched();
    if (!this.canSubmit()) {
      return;
    }
    const v = this.form.getRawValue();
    const allocations = Object.entries(this.alloc())
      .map(([orderId, amount]) => ({ orderId, amount: toApiAmount(amount) }))
      .filter((a): a is { orderId: string; amount: string } => a.amount !== null && isPositiveAmount(a.amount));
    const body: CreatePaymentRequest = {
      patientId: this.patientId(),
      amount: toApiAmount(this.amountText()) as string,
      methodId: this.methodId(),
      reference: v.reference.trim() || null,
      payer:
        this.payerType() === 'OTHER'
          ? {
              type: 'OTHER',
              name: v.payerName.trim(),
              document: v.payerDocument.trim() || null,
              relationship: v.payerRelationship.trim() || null,
            }
          : { type: 'PATIENT' },
      allocations,
      note: v.note.trim() || null,
      idempotencyKey: this.idempotencyKey,
    };
    // Hoy = ahora (el servidor pone la hora); otra fecha = mediodía del consultorio (UTC-5).
    if (v.paidAt && v.paidAt !== this.today) {
      body.paidAt = new Date(`${v.paidAt}T12:00:00-05:00`).toISOString();
    }
    if (confirmDuplicate) {
      body.confirmPossibleDuplicate = true;
    }
    this.saving.set(true);
    this.error.set(null);
    this.duplicateWarning.set(null);
    this.api.createPayment(body).pipe(whileOpen(this.destroyRef)).subscribe({
      next: () => {
        this.saving.set(false);
        this.saved.emit();
      },
      error: (e) => {
        this.saving.set(false);
        const code = errorCode(e);
        if (code === 'POSSIBLE_DUPLICATE') {
          this.duplicateWarning.set(
            errorMessage(e, 'Ya existe un pago reciente del mismo paciente, valor y medio. Confirma solo si es un pago distinto.'),
          );
        } else if (code === 'OVERPAYMENT') {
          this.error.set(
            errorMessage(e, 'La asignación supera el saldo pendiente de la orden. Actualiza la cuenta e inténtalo de nuevo.'),
          );
        } else if (code === 'STALE_VERSION') {
          this.error.set('La cuenta cambió mientras registrabas el pago. Cierra el formulario, revisa los saldos e inténtalo de nuevo.');
        } else {
          this.error.set(errorMessage(e, 'No se pudo registrar el abono.'));
        }
      },
    });
  }
}
