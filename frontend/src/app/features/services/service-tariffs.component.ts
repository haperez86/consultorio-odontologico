import { ChangeDetectionStrategy, Component, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { SessionService } from '../../core/auth/session.service';
import { SheetComponent } from '../../shared/ui/sheet.component';
import { StatusBadgeComponent } from '../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';
import { formatDate, formatDateTime } from '../../shared/util/format';
import { errorMessage } from '../../shared/util/http-errors';
import { formatMoney, isPositiveAmount, toApiAmount } from '../../shared/util/money';
import { PRICE_TYPE_LABELS, PriceType, ServicePrice, ServiceResponse, TariffStatus } from './service.models';
import { ServicesApi } from './services-api.service';

const STATUS_LABELS: Record<TariffStatus, string> = {
  PENDIENTE_VALIDACION: 'Pendiente de validación',
  VALIDADA: 'Validada',
  RECHAZADA: 'Rechazada',
};

/**
 * Tarifas de un servicio (RF-085…088): tarifa vigente, historial inmutable, proponer (`finance:tariff:propose`)
 * y validar/rechazar con motivo (`finance:tariff:validate`). Una tarifa nueva no se usa en órdenes hasta validarse.
 */
@Component({
  selector: 'app-service-tariffs',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, SheetComponent, StatusBadgeComponent, StickyActionsComponent],
  template: `
    <sn-sheet [heading]="'Tarifas: ' + service().name" (closed)="closed.emit()">
      @if (error(); as text) {
        <div class="sn-alert" role="alert">{{ text }}</div>
      }
      <h3>Tarifa vigente</h3>
      @if (service().currentPrice; as cp) {
        <p data-test="current-price"><strong>{{ formatMoney(cp.amount) }}</strong> · {{ priceTypeLabels[cp.priceType] }} · desde {{ formatDate(cp.validFrom) }}</p>
      } @else {
        <p class="sn-hint" data-test="no-current-price">Sin tarifa vigente validada.</p>
      }

      <h3>Historial</h3>
      @if (loading()) {
        <p role="status">Cargando historial…</p>
      } @else if (prices().length === 0) {
        <p class="sn-hint">Aún no hay tarifas registradas para este servicio.</p>
      } @else {
        <ul class="tariff-list">
          @for (p of prices(); track p.id) {
            <li class="tariff" data-test="tariff-row">
              <p>
                <strong>{{ formatMoney(p.amount) }}</strong> · {{ priceTypeLabels[p.priceType] }} · vigencia {{ formatDate(p.validFrom) }}
              </p>
              <p><sn-status-badge [label]="statusLabels[p.status]" [tone]="tone(p.status)" /></p>
              @if (p.reason) { <p class="sn-hint">Motivo: {{ p.reason }}</p> }
              @if (p.proposedByName || p.proposedAt) { <p class="sn-hint">Propuesta por {{ p.proposedByName ?? '—' }} · {{ formatDateTime(p.proposedAt) }}</p> }
              @if (p.decidedByName || p.decidedAt) {
                <p class="sn-hint">Decidida por {{ p.decidedByName ?? '—' }} · {{ formatDateTime(p.decidedAt) }}@if (p.decisionReason) { · {{ p.decisionReason }} }</p>
              }
              @if (canValidate() && p.status === 'PENDIENTE_VALIDACION') {
                <div class="sn-row-actions">
                  <button type="button" class="sn-btn sn-btn--gold sn-btn--sm" [disabled]="busy()" (click)="validate(p)">Validar</button>
                  <button type="button" class="sn-btn sn-btn--ghost sn-btn--danger sn-btn--sm" [disabled]="busy()" (click)="rejecting.set(p)">Rechazar</button>
                </div>
              }
            </li>
          }
        </ul>
      }

      @if (rejecting(); as target) {
        <form class="tariff-form" [formGroup]="rejectForm" (ngSubmit)="reject(target)" novalidate>
          <h3>Rechazar tarifa de {{ formatMoney(target.amount) }}</h3>
          <div class="sn-field">
            <label for="tf-reject">Motivo del rechazo</label>
            <textarea id="tf-reject" formControlName="reason" maxlength="300" rows="2"
              [attr.aria-invalid]="rejectSubmitted() && rejectForm.invalid ? 'true' : null"></textarea>
            @if (rejectSubmitted() && rejectForm.invalid) { <p class="sn-error">Indica un motivo de al menos 5 caracteres.</p> }
          </div>
          <div class="sn-row-actions">
            <button type="button" class="sn-btn sn-btn--ghost" (click)="rejecting.set(null)">Cancelar</button>
            <button type="submit" class="sn-btn sn-btn--danger" [disabled]="busy()">Confirmar rechazo</button>
          </div>
        </form>
      }

      @if (canPropose()) {
        <form class="tariff-form" [formGroup]="form" (ngSubmit)="propose()" novalidate>
          <h3>Proponer tarifa</h3>
          <div class="sn-form-grid">
            <div class="sn-field">
              <label for="tf-type">Tipo de precio</label>
              <select id="tf-type" formControlName="priceType">
                @for (t of priceTypes; track t[0]) { <option [value]="t[0]">{{ t[1] }}</option> }
              </select>
            </div>
            <div class="sn-field">
              <label for="tf-amount">Valor (COP)</label>
              <input id="tf-amount" type="text" inputmode="decimal" autocomplete="off" formControlName="amount"
                [attr.aria-invalid]="submitted() && !amountOk() ? 'true' : null" />
              @if (submitted() && !amountOk()) { <p class="sn-error">Indica un valor mayor que cero.</p> }
            </div>
            <div class="sn-field">
              <label for="tf-from">Vigente desde</label>
              <input id="tf-from" type="date" formControlName="validFrom" />
            </div>
            <div class="sn-field sn-field--wide">
              <label for="tf-reason">Motivo</label>
              <input id="tf-reason" type="text" formControlName="reason" maxlength="300" autocomplete="off"
                [attr.aria-invalid]="submitted() && form.controls.reason.invalid ? 'true' : null" />
              @if (submitted() && form.controls.reason.invalid) { <p class="sn-error">Indica un motivo de al menos 5 caracteres.</p> }
            </div>
          </div>
          <p class="sn-hint">La tarifa nace «Pendiente de validación» y no se usa en órdenes hasta que se valide.</p>
          <sn-sticky-actions>
            <button type="button" class="sn-btn sn-btn--ghost" (click)="closed.emit()">Cerrar</button>
            <button type="submit" class="sn-btn sn-btn--gold" [disabled]="busy()">{{ busy() ? 'Guardando…' : 'Proponer tarifa' }}</button>
          </sn-sticky-actions>
        </form>
      } @else {
        <sn-sticky-actions>
          <button type="button" class="sn-btn sn-btn--ghost" (click)="closed.emit()">Cerrar</button>
        </sn-sticky-actions>
      }
    </sn-sheet>
  `,
  styles: `
    .tariff-list { list-style: none; margin: 0 0 1rem; padding: 0; display: grid; gap: 0.5rem; }
    .tariff { border: 1px solid var(--sn-border); border-radius: var(--sn-radius); padding: 0.5rem 0.75rem; overflow-wrap: anywhere; }
    .tariff p { margin: 0 0 0.25rem; }
    .tariff-form { border-top: 1px solid var(--sn-border); margin-top: 1rem; padding-top: 0.5rem; }
  `,
})
export class ServiceTariffsComponent implements OnInit {
  private readonly api = inject(ServicesApi);
  private readonly session = inject(SessionService);
  private readonly fb = inject(FormBuilder);

  readonly service = input.required<ServiceResponse>();
  /** Se emite tras proponer/validar/rechazar para que la lista recargue la tarifa vigente. */
  readonly changed = output<void>();
  readonly closed = output<void>();

  protected readonly formatMoney = formatMoney;
  protected readonly formatDate = formatDate;
  protected readonly formatDateTime = formatDateTime;
  protected readonly priceTypeLabels = PRICE_TYPE_LABELS;
  protected readonly statusLabels = STATUS_LABELS;
  protected readonly priceTypes = Object.entries(PRICE_TYPE_LABELS) as [PriceType, string][];

  protected readonly canPropose = computed(() => {
    this.session.user();
    return this.session.hasPermission('finance:tariff:propose');
  });
  protected readonly canValidate = computed(() => {
    this.session.user();
    return this.session.hasPermission('finance:tariff:validate');
  });

  protected readonly prices = signal<ServicePrice[]>([]);
  protected readonly loading = signal(true);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly submitted = signal(false);
  protected readonly rejecting = signal<ServicePrice | null>(null);
  protected readonly rejectSubmitted = signal(false);

  protected readonly form = this.fb.group({
    priceType: this.fb.nonNullable.control<PriceType>('FIXED'),
    amount: this.fb.nonNullable.control('', [Validators.required]),
    validFrom: this.fb.nonNullable.control(new Date().toISOString().slice(0, 10), [Validators.required]),
    reason: this.fb.nonNullable.control('', [Validators.required, Validators.minLength(5), Validators.maxLength(300)]),
  });
  protected readonly rejectForm = this.fb.group({
    reason: this.fb.nonNullable.control('', [Validators.required, Validators.minLength(5), Validators.maxLength(300)]),
  });

  ngOnInit(): void {
    this.reloadPrices();
  }

  protected tone(s: TariffStatus) {
    return s === 'VALIDADA' ? 'ok' : s === 'RECHAZADA' ? 'danger' : 'warn';
  }

  protected amountOk(): boolean {
    return isPositiveAmount(this.form.controls.amount.value);
  }

  private reloadPrices(): void {
    this.loading.set(true);
    this.api.prices(this.service().id).subscribe({
      next: (list) => {
        this.prices.set(list);
        this.loading.set(false);
      },
      error: (e) => {
        this.loading.set(false);
        this.error.set(errorMessage(e, 'No se pudo cargar el historial de tarifas.'));
      },
    });
  }

  private afterChange(): void {
    this.busy.set(false);
    this.rejecting.set(null);
    this.changed.emit();
    this.reloadPrices();
  }

  private fail(e: unknown, fallback: string): void {
    this.busy.set(false);
    this.error.set(errorMessage(e, fallback));
  }

  protected propose(): void {
    this.submitted.set(true);
    if (!this.amountOk() || this.form.controls.reason.invalid || this.form.controls.validFrom.invalid || this.busy()) {
      return;
    }
    const v = this.form.getRawValue();
    this.busy.set(true);
    this.error.set(null);
    this.api
      .proposePrice(this.service().id, {
        priceType: v.priceType,
        amount: toApiAmount(v.amount) as string,
        validFrom: v.validFrom,
        reason: v.reason.trim(),
      })
      .subscribe({
        next: () => {
          this.form.patchValue({ amount: '', reason: '' });
          this.submitted.set(false);
          this.afterChange();
        },
        error: (e) => this.fail(e, 'No se pudo proponer la tarifa.'),
      });
  }

  protected validate(p: ServicePrice): void {
    this.busy.set(true);
    this.error.set(null);
    this.api.validatePrice(this.service().id, p.id).subscribe({
      next: () => this.afterChange(),
      error: (e) => this.fail(e, 'No se pudo validar la tarifa.'),
    });
  }

  protected reject(p: ServicePrice): void {
    this.rejectSubmitted.set(true);
    if (this.rejectForm.invalid || this.busy()) {
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    this.api.rejectPrice(this.service().id, p.id, this.rejectForm.controls.reason.value.trim()).subscribe({
      next: () => {
        this.rejectForm.reset({ reason: '' });
        this.rejectSubmitted.set(false);
        this.afterChange();
      },
      error: (e) => this.fail(e, 'No se pudo rechazar la tarifa.'),
    });
  }
}
