import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { IconComponent } from '../../../shared/ui/icon.component';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { errorMessage } from '../../../shared/util/http-errors';
import { FinanceApi } from '../finance-api.service';
import { PaymentMethod, ServiceCategory } from '../finance.models';
import { ExpenseCategoriesComponent } from './expense-categories.component';

type Editor =
  | { kind: 'method'; item: PaymentMethod | null }
  | { kind: 'category'; item: ServiceCategory | null };

type Loaded<T> = { status: 'loading' | 'ready' | 'error'; items: T[]; error: string };

/**
 * Configuración financiera (finance:config:manage): medios de pago y categorías de servicio.
 * No se siembra ningún valor: el consultorio decide qué medios y categorías existen (P-25, P-31).
 */
@Component({
  selector: 'app-finance-config-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [IconComponent, ExpenseCategoriesComponent, ReactiveFormsModule, RouterLink, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent],
  templateUrl: './finance-config.page.html',
  styleUrl: '../account/patient-account.page.scss',
})
export class FinanceConfigPage implements OnInit {
  private readonly api = inject(FinanceApi);
  private readonly fb = inject(FormBuilder);

  protected readonly methods = signal<Loaded<PaymentMethod>>({ status: 'loading', items: [], error: '' });
  protected readonly categories = signal<Loaded<ServiceCategory>>({ status: 'loading', items: [], error: '' });
  protected readonly editor = signal<Editor | null>(null);
  protected readonly saving = signal(false);
  protected readonly formError = signal<string | null>(null);
  protected readonly actionError = signal<string | null>(null);
  protected readonly submitted = signal(false);

  protected readonly form = this.fb.group({
    code: this.fb.nonNullable.control('', [Validators.maxLength(40)]),
    label: this.fb.nonNullable.control('', [Validators.required, Validators.maxLength(80)]),
    requiresReference: this.fb.nonNullable.control(false),
  });

  ngOnInit(): void {
    this.loadMethods();
    this.loadCategories();
  }

  protected loadMethods(): void {
    this.methods.update((s) => ({ ...s, status: 'loading' }));
    this.api.paymentMethods().subscribe({
      next: (items) => this.methods.set({ status: 'ready', items, error: '' }),
      error: (e) => this.methods.set({ status: 'error', items: [], error: errorMessage(e, 'No se pudieron cargar los medios de pago.') }),
    });
  }

  protected loadCategories(): void {
    this.categories.update((s) => ({ ...s, status: 'loading' }));
    this.api.serviceCategories().subscribe({
      next: (items) => this.categories.set({ status: 'ready', items, error: '' }),
      error: (e) => this.categories.set({ status: 'error', items: [], error: errorMessage(e, 'No se pudieron cargar las categorías.') }),
    });
  }

  protected openEditor(kind: 'method' | 'category', item: PaymentMethod | ServiceCategory | null): void {
    this.form.reset({
      code: item?.code ?? '',
      label: item?.label ?? '',
      requiresReference: item && 'requiresReference' in item ? item.requiresReference : false,
    });
    this.submitted.set(false);
    this.formError.set(null);
    this.editor.set(kind === 'method' ? { kind, item: item as PaymentMethod | null } : { kind, item: item as ServiceCategory | null });
  }

  protected labelInvalid(): boolean {
    return this.submitted() && this.form.controls.label.invalid;
  }

  protected codeInvalid(): boolean {
    const e = this.editor();
    return this.submitted() && !e?.item && this.form.controls.code.value.trim() === '';
  }

  protected save(): void {
    this.submitted.set(true);
    const e = this.editor();
    if (!e || this.form.controls.label.invalid || this.codeInvalid() || this.saving()) {
      return;
    }
    const v = this.form.getRawValue();
    this.saving.set(true);
    this.formError.set(null);
    const done = {
      next: () => {
        this.saving.set(false);
        this.editor.set(null);
        e.kind === 'method' ? this.loadMethods() : this.loadCategories();
      },
      error: (err: unknown) => {
        this.saving.set(false);
        this.formError.set(errorMessage(err, 'No se pudo guardar.'));
      },
    };
    if (e.kind === 'method') {
      const body = { label: v.label.trim(), requiresReference: v.requiresReference };
      (e.item
        ? this.api.updatePaymentMethod(e.item.id, { ...body, active: e.item.active })
        : this.api.createPaymentMethod({ ...body, code: v.code.trim() })
      ).subscribe(done);
    } else {
      const body = { label: v.label.trim() };
      (e.item
        ? this.api.updateServiceCategory(e.item.id, { ...body, active: e.item.active })
        : this.api.createServiceCategory({ ...body, code: v.code.trim() })
      ).subscribe(done);
    }
  }

  protected toggleMethod(m: PaymentMethod): void {
    this.actionError.set(null);
    this.api.updatePaymentMethod(m.id, { label: m.label, requiresReference: m.requiresReference, active: !m.active }).subscribe({
      next: () => this.loadMethods(),
      error: (e) => this.actionError.set(errorMessage(e, 'No se pudo cambiar el estado del medio de pago.')),
    });
  }

  protected toggleCategory(c: ServiceCategory): void {
    this.actionError.set(null);
    this.api.updateServiceCategory(c.id, { label: c.label, active: !c.active }).subscribe({
      next: () => this.loadCategories(),
      error: (e) => this.actionError.set(errorMessage(e, 'No se pudo cambiar el estado de la categoría.')),
    });
  }
}
