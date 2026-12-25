import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { whileOpen } from '../../core/navigation/while-open';
import { FormArray, FormBuilder, FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { forkJoin, of, switchMap } from 'rxjs';
import { SessionService } from '../../core/auth/session.service';
import { PlansApi } from '../clinical/plans/plans.api';
import { SheetComponent } from '../../shared/ui/sheet.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';
import { errorMessage } from '../../shared/util/http-errors';
import { compareMoney, formatMoney, isPositiveAmount, toApiAmount } from '../../shared/util/money';
import { ServiceResponse } from '../services/service.models';
import { FinanceApi } from './finance-api.service';
import { CreateOrderItem } from './finance.models';

type ItemGroup = FormGroup<{
  serviceId: FormControl<string>;
  description: FormControl<string>;
  quantity: FormControl<number>;
  unitAmount: FormControl<string>;
  reason: FormControl<string>;
}>;

/**
 * Nueva orden de trabajo (RF-090…098). Los ítems usan un servicio con tarifa vigente validada (el precio se
 * propone, no se impone) o un precio personalizado: en ese caso, o si el valor difiere de la tarifa,
 * el motivo es obligatorio (RF-087). El valor acordado de la orden lo calcula el servidor.
 */
@Component({
  selector: 'app-order-form',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, SheetComponent, StickyActionsComponent],
  templateUrl: './order-form.component.html',
  styleUrl: './finance.shared.scss',
})
export class OrderFormComponent implements OnInit {
  private readonly destroyRef = inject(DestroyRef);
  private readonly plansApi = inject(PlansApi);
  private readonly session = inject(SessionService);
  private readonly api = inject(FinanceApi);
  private readonly fb = inject(FormBuilder);

  readonly patientId = input.required<string>();
  /** Servicios activos del catálogo (con `currentPrice` cuando tienen tarifa vigente). */
  readonly services = input.required<ServiceResponse[]>();
  readonly saved = output<string>();
  readonly closed = output<void>();

  protected readonly formatMoney = formatMoney;
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly submitted = signal(false);
  /** Procedimientos del plan activo (solo lectura). `hidden` = sin permiso clínico: el selector no aparece. */
  protected readonly planState = signal<'hidden' | 'loading' | 'ready' | 'none' | 'error'>('hidden');
  protected readonly planItems = signal<{ id: string; label: string }[]>([]);
  protected readonly treatmentItemId = signal('');
  private readonly idempotencyKey = crypto.randomUUID();

  protected readonly priced = computed(() => this.services().filter((s) => !!s.currentPrice));

  protected readonly form = this.fb.group({
    description: this.fb.nonNullable.control('', [Validators.required, Validators.maxLength(200)]),
    items: this.fb.array<ItemGroup>([]),
  });

  constructor() {
    this.addItem();
  }

  ngOnInit(): void {
    if (!this.session.hasPermission('clinical:read')) {
      return;
    }
    this.planState.set('loading');
    const patientId = this.patientId();
    this.plansApi
      .list(patientId)
      .pipe(
        switchMap((plans) => {
          const active = plans.filter((p) => p.status === 'PROPUESTO' || p.status === 'EN_CURSO');
          return active.length === 0 ? of([]) : forkJoin(active.map((p) => this.plansApi.get(patientId, p.id)));
        }),
      )
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (details) => {
          const options = details.flatMap((d) =>
            d.items
              .filter((i) => i.status !== 'CANCELADO' && i.status !== 'REALIZADO')
              .map((i) => ({
                id: i.id,
                label: `${d.title} · ${i.description}${i.toothCode ? ` (diente ${i.toothCode})` : ''}`,
              })),
          );
          this.planItems.set(options);
          this.planState.set(options.length === 0 ? 'none' : 'ready');
        },
        error: (e) => {
          // Sin permiso clínico efectivo en el servidor: el selector no aparece; otro error no bloquea el formulario.
          this.planState.set(e instanceof HttpErrorResponse && e.status === 403 ? 'hidden' : 'error');
        },
      });
  }

  protected get items(): FormArray<ItemGroup> {
    return this.form.controls.items;
  }

  protected addItem(): void {
    this.items.push(
      this.fb.nonNullable.group({
        serviceId: this.fb.nonNullable.control(''),
        description: this.fb.nonNullable.control(''),
        quantity: this.fb.nonNullable.control(1, [Validators.required, Validators.min(1)]),
        unitAmount: this.fb.nonNullable.control('', [Validators.required]),
        reason: this.fb.nonNullable.control(''),
      }),
    );
  }

  protected removeItem(index: number): void {
    if (this.items.length > 1) {
      this.items.removeAt(index);
    }
  }

  private service(id: string): ServiceResponse | undefined {
    return this.priced().find((s) => s.id === id);
  }

  protected onServiceChange(index: number): void {
    const group = this.items.at(index);
    const svc = this.service(group.controls.serviceId.value);
    if (svc?.currentPrice) {
      group.controls.unitAmount.setValue(svc.currentPrice.amount);
      if (!group.controls.description.value.trim()) {
        group.controls.description.setValue(svc.name);
      }
    }
  }

  protected referenceAmount(index: number): string | null {
    return this.service(this.items.at(index).controls.serviceId.value)?.currentPrice?.amount ?? null;
  }

  /** El motivo es obligatorio con precio personalizado o si el valor difiere de la tarifa vigente. */
  protected reasonRequired(index: number): boolean {
    const g = this.items.at(index);
    const ref = this.referenceAmount(index);
    if (g.controls.serviceId.value === '' || ref === null) {
      return true;
    }
    return compareMoney(g.controls.unitAmount.value, ref) !== 0;
  }

  protected itemErrors(index: number): { description: boolean; amount: boolean; reason: boolean } {
    const g = this.items.at(index);
    return {
      description: g.controls.description.value.trim() === '',
      amount: !isPositiveAmount(g.controls.unitAmount.value),
      reason: this.reasonRequired(index) && g.controls.reason.value.trim().length < 5,
    };
  }

  protected valid(): boolean {
    if (this.form.controls.description.invalid) {
      return false;
    }
    return this.items.controls.every((g, i) => {
      const e = this.itemErrors(i);
      return g.controls.quantity.valid && !e.description && !e.amount && !e.reason;
    });
  }

  protected submit(): void {
    this.submitted.set(true);
    this.form.markAllAsTouched();
    if (!this.valid() || this.saving()) {
      return;
    }
    const items: CreateOrderItem[] = this.items.controls.map((g) => ({
      serviceId: g.controls.serviceId.value || null,
      description: g.controls.description.value.trim(),
      quantity: g.controls.quantity.value,
      unitAmount: toApiAmount(g.controls.unitAmount.value) as string,
      reason: g.controls.reason.value.trim() || null,
    }));
    this.saving.set(true);
    this.error.set(null);
    this.api
      .createOrder({
        patientId: this.patientId(),
        ...(this.treatmentItemId() ? { treatmentItemId: this.treatmentItemId() } : {}),
        description: this.form.controls.description.value.trim(),
        items,
        idempotencyKey: this.idempotencyKey,
      })
      .pipe(whileOpen(this.destroyRef))
      .subscribe({
        next: (order) => {
          this.saving.set(false);
          this.saved.emit(order.id);
        },
        error: (e) => {
          this.saving.set(false);
          this.error.set(errorMessage(e, 'No se pudo crear la orden.'));
        },
      });
  }
}
