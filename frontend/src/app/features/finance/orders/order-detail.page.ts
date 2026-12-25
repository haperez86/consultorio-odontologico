import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { whileOpen } from '../../../core/navigation/while-open';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { PlansApi } from '../../clinical/plans/plans.api';
import { SessionService } from '../../../core/auth/session.service';
import { IconComponent } from '../../../shared/ui/icon.component';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { formatDate, formatDateTime } from '../../../shared/util/format';
import { errorMessage } from '../../../shared/util/http-errors';
import { compareMoney, formatMoney, isPositiveAmount, toApiAmount } from '../../../shared/util/money';
import { FinanceApi, errorCode } from '../finance-api.service';
import {
  DISPOSITION_LABELS,
  ORDER_TRANSITIONS,
  canCancelOrder,
  orderStatusLabel,
  orderStatusTone,
} from '../finance-labels';
import { OrderStatus, OrderView, PaymentsDisposition, TransitionRequest } from '../finance.models';
import { OrderLabsComponent } from '../labs/order-labs.component';
import { todayInClinic } from '../payment-form.component';

/** Estados cuya transición exige fecha real (13.3.1): envío y recepción del laboratorio. */
const DATE_REQUIRED: OrderStatus[] = ['EN_LABORATORIO', 'RECIBIDA_LABORATORIO'];
const DATE_OPTIONAL: OrderStatus[] = ['IMPRESION_REALIZADA', 'ENTREGADA'];

/** Detalle de la orden de trabajo (RF-090…098): ítems, ajustes, fechas, bitácora y transiciones según la tabla 13.3.1. */
@Component({
  selector: 'app-order-detail-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [IconComponent, ReactiveFormsModule, RouterLink, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent, OrderLabsComponent],
  templateUrl: './order-detail.page.html',
  styleUrl: '../account/patient-account.page.scss',
})
export class OrderDetailPage implements OnInit {
  private readonly destroyRef = inject(DestroyRef);
  private readonly api = inject(FinanceApi);
  private readonly session = inject(SessionService);
  private readonly fb = inject(FormBuilder);
  private readonly plansApi = inject(PlansApi);
  /** Respaldo cuando el backend no trae `treatmentItemName`: nombre del ítem consultado en el plan (solo lectura). */
  private readonly fetchedProcedure = signal<string | null>(null);
  protected readonly procedureLabel = computed(() => {
    const o = this.order();
    return o?.treatmentItemName ?? this.fetchedProcedure();
  });

  readonly id = input.required<string>();

  protected readonly formatMoney = formatMoney;
  protected readonly formatDate = formatDate;
  protected readonly formatDateTime = formatDateTime;
  protected readonly orderStatusLabel = orderStatusLabel;
  protected readonly orderStatusTone = orderStatusTone;
  protected readonly dispositionLabels = Object.entries(DISPOSITION_LABELS) as [PaymentsDisposition, string][];

  protected readonly canWrite = computed(() => {
    this.session.user();
    return this.session.hasPermission('finance:order:write');
  });

  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly order = signal<OrderView | null>(null);
  protected readonly actionError = signal<string | null>(null);
  protected readonly busy = signal(false);

  protected readonly transitions = computed(() => {
    const o = this.order();
    return o && this.canWrite() ? ORDER_TRANSITIONS[o.status] : [];
  });
  protected readonly cancellable = computed(() => {
    const o = this.order();
    return !!o && this.canWrite() && canCancelOrder(o.status);
  });
  protected readonly hasApplied = computed(() => compareMoney(this.order()?.appliedAmount, '0') > 0);
  protected readonly hasBalance = computed(() => compareMoney(this.order()?.outstandingAmount, '0') > 0);

  // Ajuste
  protected readonly adjustOpen = signal(false);
  protected readonly adjustError = signal<string | null>(null);
  protected readonly adjustForm = this.fb.group({
    kind: this.fb.nonNullable.control<'INCREASE' | 'DECREASE'>('INCREASE'),
    amount: this.fb.nonNullable.control('', [Validators.required]),
    reason: this.fb.nonNullable.control('', [Validators.required, Validators.minLength(5), Validators.maxLength(300)]),
  });
  protected readonly adjustSubmitted = signal(false);

  // Transición
  protected readonly transitionTo = signal<OrderStatus | null>(null);
  protected readonly transitionError = signal<string | null>(null);
  protected readonly balanceWarning = signal<string | null>(null);
  protected readonly transitionForm = this.fb.group({
    occurredAt: this.fb.nonNullable.control(''),
    reason: this.fb.nonNullable.control('', [Validators.maxLength(300)]),
    receivedByName: this.fb.nonNullable.control('', [Validators.maxLength(120)]),
    deliveredByName: this.fb.nonNullable.control('', [Validators.maxLength(120)]),
  });
  protected readonly transitionSubmitted = signal(false);

  // Cancelación
  protected readonly cancelOpen = signal(false);
  protected readonly cancelError = signal<string | null>(null);
  protected readonly cancelSubmitted = signal(false);
  protected readonly cancelForm = this.fb.group({
    reason: this.fb.nonNullable.control('', [Validators.required, Validators.minLength(5), Validators.maxLength(300)]),
    paymentsDisposition: this.fb.nonNullable.control<PaymentsDisposition | ''>(''),
  });

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.status.set('loading');
    this.api.order(this.id()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (o) => {
        this.order.set(o);
        this.status.set('ready');
        this.resolveProcedure(o);
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudo cargar la orden.'));
        this.status.set('error');
      },
    });
  }

  private resolveProcedure(o: OrderView): void {
    this.fetchedProcedure.set(null);
    if (o.treatmentItemName || !o.treatmentItemId || !o.treatmentPlanId || !this.session.hasPermission('clinical:read')) {
      return;
    }
    const itemId = o.treatmentItemId;
    this.plansApi.get(o.patientId, o.treatmentPlanId).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (plan) => {
        const item = plan.items.find((i) => i.id === itemId);
        this.fetchedProcedure.set(item ? `${plan.title} · ${item.description}` : null);
      },
      error: () => this.fetchedProcedure.set(null),
    });
  }

  protected adjustmentSign(kind: string): string {
    return kind === 'INCREASE' ? 'Aumento' : 'Descuento';
  }

  protected eventLabel(e: { kind: string; fromStatus: OrderStatus | null; toStatus: OrderStatus | null }): string {
    if (e.toStatus) {
      return e.fromStatus ? `${orderStatusLabel(e.fromStatus)} → ${orderStatusLabel(e.toStatus)}` : orderStatusLabel(e.toStatus);
    }
    return e.kind;
  }

  // ---- Ajustes ----
  protected openAdjust(): void {
    this.adjustForm.reset({ kind: 'INCREASE', amount: '', reason: '' });
    this.adjustSubmitted.set(false);
    this.adjustError.set(null);
    this.adjustOpen.set(true);
  }

  protected adjustAmountInvalid(): boolean {
    return this.adjustSubmitted() && !isPositiveAmount(this.adjustForm.controls.amount.value);
  }

  protected adjustReasonInvalid(): boolean {
    return this.adjustSubmitted() && this.adjustForm.controls.reason.invalid;
  }

  protected saveAdjustment(): void {
    this.adjustSubmitted.set(true);
    const v = this.adjustForm.getRawValue();
    if (!isPositiveAmount(v.amount) || this.adjustForm.controls.reason.invalid || this.busy()) {
      return;
    }
    this.busy.set(true);
    this.adjustError.set(null);
    this.api.adjust(this.id(), { kind: v.kind, amount: toApiAmount(v.amount) as string, reason: v.reason.trim() }).pipe(whileOpen(this.destroyRef)).subscribe({
      next: (o) => {
        this.busy.set(false);
        this.order.set(o);
        this.adjustOpen.set(false);
      },
      error: (e) => {
        this.busy.set(false);
        this.adjustError.set(errorMessage(e, 'No se pudo registrar el ajuste.'));
      },
    });
  }

  // ---- Transiciones ----
  protected dateRequired(): boolean {
    const to = this.transitionTo();
    return to !== null && DATE_REQUIRED.includes(to);
  }

  protected dateShown(): boolean {
    const to = this.transitionTo();
    return to !== null && (DATE_REQUIRED.includes(to) || DATE_OPTIONAL.includes(to));
  }

  protected dateLabel(): string {
    switch (this.transitionTo()) {
      case 'EN_LABORATORIO':
        return 'Fecha de envío al laboratorio';
      case 'RECIBIDA_LABORATORIO':
        return 'Fecha de recepción del laboratorio';
      case 'IMPRESION_REALIZADA':
        return 'Fecha de la toma de impresión (opcional)';
      default:
        return 'Fecha real de entrega (opcional)';
    }
  }

  protected startTransition(to: OrderStatus): void {
    this.transitionForm.reset({ occurredAt: to === 'ENTREGADA' || DATE_REQUIRED.includes(to) ? todayInClinic() : '', reason: '', receivedByName: '', deliveredByName: '' });
    this.transitionSubmitted.set(false);
    this.transitionError.set(null);
    this.balanceWarning.set(null);
    this.transitionTo.set(to);
  }

  protected receiverMissing(): boolean {
    return this.transitionTo() === 'ENTREGADA' && this.transitionForm.controls.receivedByName.value.trim() === '';
  }

  protected dateMissing(): boolean {
    return this.dateRequired() && this.transitionForm.controls.occurredAt.value === '';
  }

  protected submitTransition(confirmBalance = false): void {
    this.transitionSubmitted.set(true);
    const to = this.transitionTo();
    if (!to || this.receiverMissing() || this.dateMissing() || this.busy()) {
      return;
    }
    const v = this.transitionForm.getRawValue();
    const body: TransitionRequest = { toStatus: to };
    if (v.reason.trim()) {
      body.reason = v.reason.trim();
    }
    if (v.occurredAt && this.dateShown()) {
      body.occurredAt = new Date(`${v.occurredAt}T12:00:00-05:00`).toISOString();
    }
    if (to === 'ENTREGADA') {
      body.receivedByName = v.receivedByName.trim();
      if (v.deliveredByName.trim()) {
        body.deliveredByName = v.deliveredByName.trim();
      }
    }
    if (confirmBalance) {
      body.confirmDeliveryWithBalance = true;
    }
    this.busy.set(true);
    this.transitionError.set(null);
    this.api.transition(this.id(), body).pipe(whileOpen(this.destroyRef)).subscribe({
      next: (o) => {
        this.busy.set(false);
        this.order.set(o);
        this.transitionTo.set(null);
      },
      error: (e) => {
        this.busy.set(false);
        if (errorCode(e) === 'BALANCE_PENDING') {
          this.balanceWarning.set(
            errorMessage(e, 'La orden tiene saldo pendiente. Confirma solo si el consultorio autoriza entregar con saldo.'),
          );
        } else {
          this.transitionError.set(errorMessage(e, 'No se pudo cambiar el estado de la orden.'));
        }
      },
    });
  }

  // ---- Cancelación ----
  protected openCancel(): void {
    this.cancelForm.reset({ reason: '', paymentsDisposition: '' });
    this.cancelSubmitted.set(false);
    this.cancelError.set(null);
    this.cancelOpen.set(true);
  }

  protected dispositionMissing(): boolean {
    return this.cancelSubmitted() && this.hasApplied() && this.cancelForm.controls.paymentsDisposition.value === '';
  }

  protected submitCancel(): void {
    this.cancelSubmitted.set(true);
    const v = this.cancelForm.getRawValue();
    if (this.cancelForm.controls.reason.invalid || (this.hasApplied() && v.paymentsDisposition === '') || this.busy()) {
      return;
    }
    this.busy.set(true);
    this.cancelError.set(null);
    this.api
      .cancel(this.id(), {
        reason: v.reason.trim(),
        ...(this.hasApplied() && v.paymentsDisposition !== '' ? { paymentsDisposition: v.paymentsDisposition } : {}),
      })
      .pipe(whileOpen(this.destroyRef))
      .subscribe({
        next: (o) => {
          this.busy.set(false);
          this.order.set(o);
          this.cancelOpen.set(false);
        },
        error: (e) => {
          this.busy.set(false);
          this.cancelError.set(errorMessage(e, 'No se pudo cancelar la orden.'));
        },
      });
  }
}
