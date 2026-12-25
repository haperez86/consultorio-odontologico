import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { SessionService } from '../../../core/auth/session.service';
import { FilterBarComponent } from '../../../shared/ui/filter-bar.component';
import { IconComponent } from '../../../shared/ui/icon.component';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { formatDate, formatDateTime } from '../../../shared/util/format';
import { errorMessage } from '../../../shared/util/http-errors';
import { centsToString, formatMoney, isPositiveAmount, sumCents, toApiAmount } from '../../../shared/util/money';
import { FinanceApi } from '../finance-api.service';
import { ExpenseCategory, ExpenseView, isExpenseVoided } from '../finance-costs.models';
import { PaymentMethod } from '../finance.models';
import { todayInClinic } from '../payment-form.component';
import { ReasonDialogComponent } from '../reason-dialog.component';

/** Tipos y tamaño que se aceptan en el adjunto (PDF o imagen). El servidor valida de nuevo (límite del módulo de almacenamiento). */
export const EXPENSE_ATTACHMENT_ACCEPT = 'application/pdf,image/png,image/jpeg';
const ATTACHMENT_TYPES = EXPENSE_ATTACHMENT_ACCEPT.split(',');

/**
 * Gastos (RF-108…111, CA-47). Los anulados se muestran siempre que el filtro «Incluir anulados» esté activo (por defecto),
 * distinguibles y con su motivo; nunca desaparecen en silencio. Un gasto no se edita ni se elimina: solo se anula con motivo.
 * Los pagos a laboratorio NO son gastos (RF-109): se registran en Laboratorios.
 */
@Component({
  selector: 'app-expenses-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [FilterBarComponent, IconComponent, ReactiveFormsModule, RouterLink, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent, ReasonDialogComponent],
  templateUrl: './expenses.page.html',
  styleUrls: ['../account/patient-account.page.scss', '../finance.shared.scss', './expenses.page.scss'],
})
export class ExpensesPage implements OnInit {
  private readonly api = inject(FinanceApi);
  private readonly session = inject(SessionService);
  private readonly fb = inject(FormBuilder);

  protected readonly formatMoney = formatMoney;
  protected readonly formatDate = formatDate;
  protected readonly formatDateTime = formatDateTime;
  protected readonly isVoided = isExpenseVoided;
  protected readonly attachmentAccept = EXPENSE_ATTACHMENT_ACCEPT;
  protected readonly today = todayInClinic();

  protected readonly perms = computed(() => {
    this.session.user();
    const has = (p: string) => this.session.hasPermission(p);
    return { write: has('finance:expense:write'), void: has('finance:expense:void'), config: has('finance:config:manage') };
  });

  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly items = signal<ExpenseView[]>([]);
  protected readonly categories = signal<ExpenseCategory[]>([]);
  protected readonly methods = signal<PaymentMethod[]>([]);
  protected readonly lookupError = signal(false);
  protected readonly actionError = signal<string | null>(null);

  /** Filtros aplicados que difieren de los iniciales. */
  protected readonly activeFilters = signal(0);
  protected readonly filter = this.fb.nonNullable.group({
    from: '',
    to: '',
    categoryId: '',
    includeVoided: true,
  });

  protected readonly activeCategories = computed(() => this.categories().filter((c) => c.active));
  protected readonly activeMethods = computed(() => this.methods().filter((m) => m.active));
  /** Total de los gastos VIGENTES del listado: los anulados no suman. */
  protected readonly activeTotal = computed(() =>
    centsToString(sumCents(this.items().filter((e) => !isExpenseVoided(e)).map((e) => e.amount))),
  );
  protected readonly voidedCount = computed(() => this.items().filter(isExpenseVoided).length);

  // Alta
  protected readonly createOpen = signal(false);
  protected readonly saving = signal(false);
  protected readonly formError = signal<string | null>(null);
  protected readonly submitted = signal(false);
  protected readonly file = signal<File | null>(null);
  protected readonly fileError = signal<string | null>(null);
  private idempotencyKey = crypto.randomUUID();
  protected readonly form = this.fb.nonNullable.group({
    expenseDate: [this.today, [Validators.required]],
    concept: ['', [Validators.required, Validators.maxLength(200)]],
    categoryId: ['', [Validators.required]],
    amount: ['', [Validators.required]],
    methodId: ['', [Validators.required]],
    responsibleName: ['', [Validators.required, Validators.maxLength(120)]],
    supplierName: ['', [Validators.maxLength(120)]],
    note: ['', [Validators.maxLength(300)]],
  });

  // Anulación
  protected readonly voidFor = signal<ExpenseView | null>(null);
  protected readonly voidBusy = signal(false);
  protected readonly voidError = signal<string | null>(null);

  ngOnInit(): void {
    this.load();
    this.api.expenseCategories().subscribe({ next: (c) => this.categories.set(c), error: () => this.lookupError.set(true) });
    this.api.paymentMethods().subscribe({ next: (m) => this.methods.set(m), error: () => this.lookupError.set(true) });
  }

  protected load(): void {
    this.status.set('loading');
    const f = this.filter.getRawValue();
    this.activeFilters.set([f.from, f.to, f.categoryId, !f.includeVoided].filter(Boolean).length);
    this.api
      .expenses({
        from: f.from || undefined,
        to: f.to || undefined,
        categoryId: f.categoryId || undefined,
        includeVoided: f.includeVoided,
      })
      .subscribe({
        next: (items) => {
          this.items.set(items);
          this.status.set('ready');
        },
        error: (e) => {
          this.loadError.set(errorMessage(e, 'No se pudieron cargar los gastos.'));
          this.status.set('error');
        },
      });
  }

  protected rangeInvalid(): boolean {
    const f = this.filter.getRawValue();
    return f.from !== '' && f.to !== '' && f.from > f.to;
  }

  protected applyFilter(): void {
    if (!this.rangeInvalid()) {
      this.load();
    }
  }

  protected clearFilter(): void {
    this.filter.reset({ from: '', to: '', categoryId: '', includeVoided: true });
    this.load();
  }

  protected categoryLabel(e: ExpenseView): string {
    return e.category.label;
  }

  protected methodLabel(e: ExpenseView): string {
    return e.method.label;
  }

  // ---- Alta ----
  protected openCreate(): void {
    this.form.reset({ expenseDate: this.today, concept: '', categoryId: '', amount: '', methodId: '', responsibleName: '', supplierName: '', note: '' });
    this.file.set(null);
    this.fileError.set(null);
    this.formError.set(null);
    this.submitted.set(false);
    this.idempotencyKey = crypto.randomUUID();
    this.createOpen.set(true);
  }

  protected onFile(input: HTMLInputElement): void {
    const picked = input.files?.[0] ?? null;
    this.fileError.set(null);
    if (picked && !ATTACHMENT_TYPES.includes(picked.type)) {
      this.file.set(null);
      input.value = '';
      this.fileError.set('El adjunto debe ser un PDF o una imagen (PNG o JPG).');
      return;
    }
    this.file.set(picked);
  }

  protected amountInvalid(): boolean {
    return this.submitted() && !isPositiveAmount(this.form.controls.amount.value);
  }

  protected fieldInvalid(name: 'expenseDate' | 'concept' | 'categoryId' | 'methodId' | 'responsibleName'): boolean {
    return this.submitted() && this.form.controls[name].invalid;
  }

  protected dateInFuture(): boolean {
    return this.form.controls.expenseDate.value > this.today;
  }

  protected save(): void {
    this.submitted.set(true);
    if (this.form.invalid || !isPositiveAmount(this.form.controls.amount.value) || this.dateInFuture() || this.saving()) {
      return;
    }
    const v = this.form.getRawValue();
    this.saving.set(true);
    this.formError.set(null);
    this.api
      .createExpense({
        expenseDate: v.expenseDate,
        concept: v.concept.trim(),
        categoryId: v.categoryId,
        amount: toApiAmount(v.amount) as string,
        methodId: v.methodId,
        responsibleName: v.responsibleName.trim(),
        supplierName: v.supplierName.trim() || null,
        note: v.note.trim() || null,
        idempotencyKey: this.idempotencyKey,
      })
      .subscribe({
        next: (created) => {
          const attachment = this.file();
          if (!attachment) {
            this.finishCreate(null);
            return;
          }
          this.api.uploadExpenseAttachment(created.id, attachment).subscribe({
            next: () => this.finishCreate(null),
            error: (e) =>
              this.finishCreate(
                `El gasto quedó registrado, pero no se pudo subir el adjunto: ${errorMessage(e, 'error desconocido')}`,
              ),
          });
        },
        error: (e) => {
          this.saving.set(false);
          this.formError.set(errorMessage(e, 'No se pudo registrar el gasto.'));
        },
      });
  }

  private finishCreate(warning: string | null): void {
    this.saving.set(false);
    this.createOpen.set(false);
    this.actionError.set(warning);
    this.load();
  }

  // ---- Adjunto ----
  protected openAttachment(e: ExpenseView): void {
    this.actionError.set(null);
    this.api.expenseAttachment(e.id).subscribe({
      next: (blob) => {
        const url = URL.createObjectURL(blob);
        window.open(url, '_blank', 'noopener');
        setTimeout(() => URL.revokeObjectURL(url), 60_000);
      },
      error: (err) => this.actionError.set(errorMessage(err, 'No se pudo abrir el adjunto.')),
    });
  }

  // ---- Anulación ----
  protected askVoid(e: ExpenseView): void {
    this.voidError.set(null);
    this.voidFor.set(e);
  }

  protected confirmVoid(reason: string): void {
    const e = this.voidFor();
    if (!e || this.voidBusy()) {
      return;
    }
    this.voidBusy.set(true);
    this.voidError.set(null);
    this.api.voidExpense(e.id, reason).subscribe({
      next: () => {
        this.voidBusy.set(false);
        this.voidFor.set(null);
        this.load();
      },
      error: (err) => {
        this.voidBusy.set(false);
        this.voidError.set(errorMessage(err, 'No se pudo anular el gasto.'));
      },
    });
  }
}
