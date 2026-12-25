import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { whileOpen } from '../../../core/navigation/while-open';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { SessionService } from '../../../core/auth/session.service';
import { IconComponent } from '../../../shared/ui/icon.component';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { formatDate, formatDateTime } from '../../../shared/util/format';
import { errorMessage } from '../../../shared/util/http-errors';
import { formatMoney, isPositiveAmount, toApiAmount } from '../../../shared/util/money';
import { FinanceApi } from '../finance-api.service';
import { LabBalance, LabDatesRequest, LabOrderView, LabPaymentView, isLabPaymentVoided } from '../finance-costs.models';
import { PaymentMethod } from '../finance.models';
import { ReasonDialogComponent } from '../reason-dialog.component';
import { LabPaymentFormComponent } from './lab-payment-form.component';

type DateField = 'requestedOn' | 'receivedOn' | 'deliveredOn';

/**
 * Detalle de un laboratorio (RF-112…116): saldo (costo registrado, pagado, pendiente, pagos sin asignar), trabajos con sus
 * tres fechas explícitas y separadas (solicitado, recibido, entregado), costo vigente con historial y pagos al laboratorio
 * (anulables con motivo). Costos y pagos solo con `finance:lab:read`; escribir, pagar y anular tienen permisos propios.
 */
@Component({
  selector: 'app-laboratory-detail-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    IconComponent,
    ReactiveFormsModule,
    RouterLink,
    SheetComponent,
    StateMessageComponent,
    StatusBadgeComponent,
    StickyActionsComponent,
    ReasonDialogComponent,
    LabPaymentFormComponent,
  ],
  templateUrl: './laboratory-detail.page.html',
  styleUrls: ['../account/patient-account.page.scss', '../finance.shared.scss'],
})
export class LaboratoryDetailPage implements OnInit {
  private readonly destroyRef = inject(DestroyRef);
  private readonly api = inject(FinanceApi);
  private readonly session = inject(SessionService);
  private readonly fb = inject(FormBuilder);

  readonly id = input.required<string>();

  protected readonly formatMoney = formatMoney;
  protected readonly formatDate = formatDate;
  protected readonly formatDateTime = formatDateTime;
  protected readonly isVoided = isLabPaymentVoided;

  protected readonly perms = computed(() => {
    this.session.user();
    const has = (p: string) => this.session.hasPermission(p);
    return { write: has('finance:lab:write'), pay: has('finance:lab:pay'), void: has('finance:lab:void') };
  });

  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly balance = signal<LabBalance | null>(null);
  protected readonly labName = signal<string | null>(null);
  protected readonly methods = signal<PaymentMethod[]>([]);
  protected readonly actionError = signal<string | null>(null);
  protected readonly busy = signal(false);

  protected readonly payments = signal<LabPaymentView[]>([]);
  protected readonly payStatus = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly payError = signal('');
  protected readonly cards = computed(() => {
    const b = this.balance();
    if (!b) {
      return [];
    }
    return [
      { key: 'cost', label: 'Costo registrado', note: 'Lo que se debe por los trabajos (costo vigente)', value: b.costRegistered },
      { key: 'paid', label: 'Pagado', note: 'Dinero entregado al laboratorio, sin pagos anulados', value: b.paid },
      { key: 'outstanding', label: 'Pendiente', note: 'Costo registrado menos pagado', value: b.outstanding },
      { key: 'unapplied', label: 'Pagos sin asignar', note: 'Dinero pagado sin asignar a trabajos', value: b.unappliedPayments },
    ];
  });

  // Detalle de un trabajo
  protected readonly detail = signal<LabOrderView | null>(null);
  protected readonly detailError = signal<string | null>(null);

  // Costo
  protected readonly costFor = signal<LabOrderView | null>(null);
  protected readonly costError = signal<string | null>(null);
  protected readonly costSubmitted = signal(false);
  protected readonly costForm = this.fb.nonNullable.group({
    amount: ['', [Validators.required]],
    reason: ['', [Validators.maxLength(300)]],
  });

  // Fechas
  protected readonly datesFor = signal<LabOrderView | null>(null);
  protected readonly datesError = signal<string | null>(null);
  protected readonly datesSubmitted = signal(false);
  protected readonly datesForm = this.fb.nonNullable.group({
    requestedOn: '',
    receivedOn: '',
    deliveredOn: '',
    reason: ['', [Validators.maxLength(300)]],
  });

  // Pago y anulación
  protected readonly paymentOpen = signal(false);
  protected readonly voidFor = signal<LabPaymentView | null>(null);
  protected readonly voidError = signal<string | null>(null);

  ngOnInit(): void {
    this.load();
    this.api.laboratories().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (list) => this.labName.set(list.find((l) => l.id === this.id())?.name ?? null),
      error: () => this.labName.set(null),
    });
    if (this.perms().pay) {
      this.api.paymentMethods().subscribe({ next: (m) => this.methods.set(m), error: () => this.methods.set([]) });
    }
  }

  protected loadPayments(): void {
    this.payStatus.set('loading');
    this.api.labPayments(this.id()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (list) => {
        this.payments.set(list);
        this.payStatus.set('ready');
      },
      error: (e) => {
        this.payError.set(errorMessage(e, 'No se pudo cargar el historial de pagos al laboratorio.'));
        this.payStatus.set('error');
      },
    });
  }

  /** El backend entrega solo `labOrderId` y `amount`: el número se toma de la lista de trabajos ya cargada. */
  protected allocationLabel(a: { labOrderId: string }): string {
    const job = this.balance()?.orders.find((o) => o.id === a.labOrderId);
    return job?.workOrderNumber ?? 'Trabajo';
  }

  protected load(): void {
    this.loadPayments();
    this.status.set('loading');
    this.api.laboratoryBalance(this.id()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (b) => {
        this.balance.set(b);
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudo cargar el laboratorio.'));
        this.status.set('error');
      },
    });
  }

  private reload(): void {
    this.actionError.set(null);
    this.api.labPayments(this.id()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (list) => {
        this.payments.set(list);
        this.payStatus.set('ready');
      },
      error: (e) => this.actionError.set(errorMessage(e, 'No se pudo actualizar el historial de pagos.')),
    });
    this.api.laboratoryBalance(this.id()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (b) => this.balance.set(b),
      error: (e) => this.actionError.set(errorMessage(e, 'No se pudo actualizar el laboratorio.')),
    });
  }

  protected costKindLabel(kind: string): string {
    return kind === 'ADJUSTED' ? 'Ajuste de costo' : 'Costo acordado';
  }

  protected dateEventLabel(field: string | null | undefined): string {
    switch (field) {
      case 'REQUESTED':
        return 'Fecha de solicitud';
      case 'RECEIVED':
        return 'Fecha de recepción';
      case 'DELIVERED':
        return 'Fecha de entrega';
      default:
        return field ?? 'Fecha';
    }
  }

  // ---- Detalle ----
  protected openDetail(o: LabOrderView): void {
    this.detail.set(o);
    this.detailError.set(null);
    this.api.labOrder(o.id).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (full) => this.detail.set(full),
      error: (e) => this.detailError.set(errorMessage(e, 'No se pudo cargar el historial del trabajo.')),
    });
  }

  // ---- Costo / ajuste ----
  protected hasCost(o: LabOrderView): boolean {
    return o.cost !== null && o.cost !== undefined;
  }

  protected openCost(o: LabOrderView): void {
    this.costForm.reset({ amount: '', reason: '' });
    this.costSubmitted.set(false);
    this.costError.set(null);
    this.costFor.set(o);
  }

  protected costAmountInvalid(): boolean {
    return this.costSubmitted() && !isPositiveAmount(this.costForm.controls.amount.value);
  }

  protected costReasonMissing(): boolean {
    const o = this.costFor();
    return !!o && this.hasCost(o) && this.costForm.controls.reason.value.trim().length < 5;
  }

  protected saveCost(): void {
    this.costSubmitted.set(true);
    const o = this.costFor();
    if (!o || this.busy() || !isPositiveAmount(this.costForm.controls.amount.value) || this.costReasonMissing()) {
      return;
    }
    const v = this.costForm.getRawValue();
    const adjusted = this.hasCost(o);
    this.busy.set(true);
    this.costError.set(null);
    this.api
      .addLabCost(o.id, {
        amount: toApiAmount(v.amount) as string,
        kind: adjusted ? 'ADJUSTED' : 'AGREED',
        ...(v.reason.trim() ? { reason: v.reason.trim() } : {}),
      })
      .pipe(whileOpen(this.destroyRef))
      .subscribe({
        next: () => {
          this.busy.set(false);
          this.costFor.set(null);
          this.reload();
        },
        error: (e) => {
          this.busy.set(false);
          this.costError.set(errorMessage(e, 'No se pudo registrar el costo.'));
        },
      });
  }

  // ---- Fechas ----
  protected openDates(o: LabOrderView): void {
    this.datesForm.reset({
      requestedOn: o.dates.requestedOn ?? '',
      receivedOn: o.dates.receivedOn ?? '',
      deliveredOn: o.dates.deliveredOn ?? '',
      reason: '',
    });
    this.datesSubmitted.set(false);
    this.datesError.set(null);
    this.datesFor.set(o);
  }

  private changedDates(): { body: LabDatesRequest; changesExisting: boolean; cleared: boolean } {
    const o = this.datesFor();
    const v = this.datesForm.getRawValue();
    const body: LabDatesRequest = {};
    let changesExisting = false;
    let cleared = false;
    for (const f of ['requestedOn', 'receivedOn', 'deliveredOn'] as DateField[]) {
      const before = o?.dates[f] ?? '';
      if (v[f] === before) {
        continue;
      }
      if (v[f] === '') {
        cleared = true;
        continue;
      }
      body[f] = v[f];
      changesExisting = changesExisting || before !== '';
    }
    return { body, changesExisting, cleared };
  }

  protected datesIssue(): string | null {
    if (!this.datesSubmitted()) {
      return null;
    }
    const { body, changesExisting, cleared } = this.changedDates();
    if (cleared) {
      return 'Una fecha ya registrada no se borra: cámbiala por la correcta indicando el motivo.';
    }
    if (Object.keys(body).length === 0) {
      return 'No hay cambios que guardar.';
    }
    if (changesExisting && this.datesForm.controls.reason.value.trim().length < 5) {
      return 'Cambiar una fecha ya registrada exige un motivo de al menos 5 caracteres.';
    }
    return null;
  }

  protected saveDates(): void {
    this.datesSubmitted.set(true);
    const o = this.datesFor();
    if (!o || this.busy() || this.datesIssue() !== null) {
      return;
    }
    const { body, changesExisting } = this.changedDates();
    if (changesExisting) {
      body.reason = this.datesForm.controls.reason.value.trim();
    }
    this.busy.set(true);
    this.datesError.set(null);
    this.api.setLabOrderDates(o.id, body).pipe(whileOpen(this.destroyRef)).subscribe({
      next: () => {
        this.busy.set(false);
        this.datesFor.set(null);
        this.reload();
      },
      error: (e) => {
        this.busy.set(false);
        this.datesError.set(errorMessage(e, 'No se pudieron guardar las fechas.'));
      },
    });
  }

  // ---- Pago ----
  protected onPaymentSaved(): void {
    this.paymentOpen.set(false);
    this.reload();
  }

  protected askVoid(p: LabPaymentView): void {
    this.voidError.set(null);
    this.voidFor.set(p);
  }

  protected confirmVoid(reason: string): void {
    const p = this.voidFor();
    if (!p || this.busy()) {
      return;
    }
    this.busy.set(true);
    this.voidError.set(null);
    this.api.voidLabPayment(p.id, reason).pipe(whileOpen(this.destroyRef)).subscribe({
      next: () => {
        this.busy.set(false);
        this.voidFor.set(null);
        this.reload();
      },
      error: (e) => {
        this.busy.set(false);
        const err = e as { status?: number; error?: { code?: string } };
        if (err.error?.code === 'ALREADY_VOIDED') {
          this.voidError.set('Este pago ya había sido anulado. Se actualizó la lista.');
          this.reload();
          return;
        }
        this.voidError.set(
          err.status === 403
            ? 'No tienes permiso para anular pagos a laboratorios.'
            : errorMessage(e, 'No se pudo anular el pago al laboratorio.'),
        );
      },
    });
  }
}
