import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { whileOpen } from '../../../core/navigation/while-open';
import { RouterLink } from '@angular/router';
import { SessionService } from '../../../core/auth/session.service';
import { IconComponent } from '../../../shared/ui/icon.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { formatDate, formatDateTime, fullName } from '../../../shared/util/format';
import { errorMessage } from '../../../shared/util/http-errors';
import { compareMoney, formatMoney } from '../../../shared/util/money';
import { PatientsApi } from '../../patients/patients-api.service';
import { ServiceResponse } from '../../services/service.models';
import { ServicesApi } from '../../services/services-api.service';
import { FinanceApi } from '../finance-api.service';
import { orderStatusLabel, orderStatusTone } from '../finance-labels';
import { PatientAccount, PaymentMethod, PaymentView } from '../finance.models';
import { CreditFormComponent } from '../credit-form.component';
import { OrderFormComponent } from '../order-form.component';
import { PaymentFormComponent } from '../payment-form.component';
import { ReasonDialogComponent } from '../reason-dialog.component';
import { ReceiptSheetComponent } from '../receipt-sheet.component';
import { RefundFormComponent } from '../refund-form.component';

type ReasonAction =
  | { kind: 'reverse'; payment: PaymentView }
  | { kind: 'release'; payment: PaymentView; allocationId: string; orderNumber: string };

/**
 * Cuenta del paciente (RF-102, RF-106, 13.9). Los saldos los calcula el servidor; aquí solo se muestran,
 * diferenciando el valor acordado (órdenes) del dinero recibido (pagos). Las acciones aparecen según los
 * permisos de la sesión (solo UX; el backend autoriza).
 */
@Component({
  selector: 'app-patient-account-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    IconComponent,
    RouterLink,
    StateMessageComponent,
    StatusBadgeComponent,
    PaymentFormComponent,
    OrderFormComponent,
    RefundFormComponent,
    CreditFormComponent,
    ReasonDialogComponent,
    ReceiptSheetComponent,
  ],
  templateUrl: './patient-account.page.html',
  styleUrl: './patient-account.page.scss',
})
export class PatientAccountPage implements OnInit {
  private readonly destroyRef = inject(DestroyRef);
  private readonly api = inject(FinanceApi);
  private readonly patientsApi = inject(PatientsApi);
  private readonly servicesApi = inject(ServicesApi);
  private readonly session = inject(SessionService);

  readonly id = input.required<string>();

  protected readonly formatMoney = formatMoney;
  protected readonly formatDate = formatDate;
  protected readonly formatDateTime = formatDateTime;
  protected readonly orderStatusLabel = orderStatusLabel;
  protected readonly orderStatusTone = orderStatusTone;

  protected readonly perms = computed(() => {
    this.session.user();
    const has = (p: string) => this.session.hasPermission(p);
    return {
      orderWrite: has('finance:order:write'),
      paymentWrite: has('finance:payment:write'),
      paymentVoid: has('finance:payment:void'),
      refund: has('finance:refund'),
      config: has('finance:config:manage'),
    };
  });

  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly account = signal<PatientAccount | null>(null);
  protected readonly patientName = signal<string | null>(null);
  protected readonly methods = signal<PaymentMethod[] | null>(null);
  protected readonly methodsError = signal(false);
  protected readonly actionError = signal<string | null>(null);

  protected readonly paymentOpen = signal(false);
  protected readonly orderOpen = signal(false);
  protected readonly orderServices = signal<ServiceResponse[]>([]);
  protected readonly refundFor = signal<PaymentView | null>(null);
  protected readonly creditFor = signal<PaymentView | null>(null);
  protected readonly receiptFor = signal<string | null>(null);
  protected readonly reasonAction = signal<ReasonAction | null>(null);
  protected readonly busy = signal(false);
  protected readonly dialogError = signal<string | null>(null);

  protected readonly openOrders = computed(() =>
    (this.account()?.orders ?? []).filter((o) => o.status !== 'CANCELADA' && compareMoney(o.outstandingAmount, '0') > 0),
  );
  protected readonly balanceCards = computed(() => {
    const b = this.account()?.balances;
    if (!b) {
      return [];
    }
    return [
      { key: 'agreed', label: 'Valor acordado', note: 'Suma de las órdenes de trabajo', value: b.agreed },
      { key: 'received', label: 'Dinero recibido', note: 'Pagos no revertidos', value: b.received },
      { key: 'applied', label: 'Aplicado a órdenes', note: 'Dinero asignado a órdenes', value: b.applied },
      { key: 'outstanding', label: 'Saldo pendiente', note: 'Acordado menos aplicado', value: b.outstanding },
      { key: 'credit', label: 'Saldo a favor', note: 'Dinero recibido sin aplicar', value: b.credit },
      { key: 'refunded', label: 'Devuelto', note: 'Devoluciones registradas', value: b.refunded },
    ];
  });

  ngOnInit(): void {
    this.load();
    this.patientsApi.get(this.id()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (p) => this.patientName.set(fullName(p)),
      error: () => this.patientName.set(null),
    });
    const p = this.perms();
    if (p.paymentWrite || p.refund) {
      this.api.paymentMethods().subscribe({
        next: (m) => this.methods.set(m),
        error: () => this.methodsError.set(true),
      });
    }
  }

  protected load(): void {
    this.status.set('loading');
    this.api.account(this.id()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (a) => {
        this.account.set(a);
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudo cargar la cuenta del paciente.'));
        this.status.set('error');
      },
    });
  }

  private reload(): void {
    this.actionError.set(null);
    this.api.account(this.id()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (a) => this.account.set(a),
      error: (e) => this.actionError.set(errorMessage(e, 'No se pudo actualizar la cuenta.')),
    });
  }

  protected paymentTone(p: PaymentView) {
    return p.status === 'ACTIVE' ? 'ok' : 'danger';
  }

  protected paymentStatusLabel(p: PaymentView): string {
    return p.status === 'ACTIVE' ? 'Activo' : 'Revertido';
  }

  protected hasRefund(p: PaymentView): boolean {
    return compareMoney(p.refunded, '0') > 0;
  }

  protected canRefund(p: PaymentView): boolean {
    return this.perms().refund && p.status === 'ACTIVE' && compareMoney(p.unapplied, '0') > 0;
  }

  /** Saldo a favor aplicable: pago activo con dinero sin aplicar y alguna orden con saldo. */
  protected canApplyCredit(p: PaymentView): boolean {
    return (
      this.perms().paymentWrite &&
      p.status === 'ACTIVE' &&
      compareMoney(p.unapplied, '0') > 0 &&
      this.openOrders().length > 0
    );
  }

  protected onCreditSaved(): void {
    this.creditFor.set(null);
    this.reload();
  }

  // Abono
  protected openPayment(): void {
    this.paymentOpen.set(true);
  }

  protected onPaymentSaved(): void {
    this.paymentOpen.set(false);
    this.reload();
  }

  // Orden
  protected openOrder(): void {
    this.actionError.set(null);
    this.servicesApi.list(true).subscribe({
      next: (list) => {
        this.orderServices.set(list);
        this.orderOpen.set(true);
      },
      error: () => {
        // Sin catálogo (p. ej. sin permiso de servicios): la orden se puede crear con precio personalizado.
        this.orderServices.set([]);
        this.orderOpen.set(true);
      },
    });
  }

  protected onOrderSaved(): void {
    this.orderOpen.set(false);
    this.reload();
  }

  // Reversión y liberación
  protected askReverse(payment: PaymentView): void {
    this.dialogError.set(null);
    this.reasonAction.set({ kind: 'reverse', payment });
  }

  protected askRelease(payment: PaymentView, allocationId: string, orderNumber: string): void {
    this.dialogError.set(null);
    this.reasonAction.set({ kind: 'release', payment, allocationId, orderNumber });
  }

  protected reasonHeading(a: ReasonAction): string {
    return a.kind === 'reverse' ? `Revertir pago ${a.payment.number}` : `Liberar asignación de ${a.payment.number}`;
  }

  protected reasonHint(a: ReasonAction): string {
    return a.kind === 'reverse'
      ? 'La reversión conserva el pago original, registra el motivo y deja sin efecto sus asignaciones. No se puede deshacer.'
      : `Se libera lo asignado a ${a.orderNumber}: el dinero queda sin aplicar y vuelve a ser saldo a favor.`;
  }

  protected confirmReason(reason: string): void {
    const a = this.reasonAction();
    if (!a || this.busy()) {
      return;
    }
    this.busy.set(true);
    this.dialogError.set(null);
    const call =
      a.kind === 'reverse'
        ? this.api.reversePayment(a.payment.id, reason)
        : this.api.releaseAllocation(a.payment.id, a.allocationId, reason);
    call.pipe(whileOpen(this.destroyRef)).subscribe({
      next: () => {
        this.busy.set(false);
        this.reasonAction.set(null);
        this.reload();
      },
      error: (e) => {
        this.busy.set(false);
        this.dialogError.set(errorMessage(e, 'No se pudo completar la operación.'));
      },
    });
  }

  protected onRefundSaved(): void {
    this.refundFor.set(null);
    this.reload();
  }
}
