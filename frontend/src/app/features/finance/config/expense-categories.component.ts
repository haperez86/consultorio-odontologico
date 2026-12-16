import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { errorMessage } from '../../../shared/util/http-errors';
import { FinanceApi } from '../finance-api.service';
import { ExpenseCategory } from '../finance-costs.models';

/** Categorías de gasto (P-31): administrables con `finance:config:manage`; no se siembra ninguna. */
@Component({
  selector: 'app-expense-categories',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent],
  styleUrl: '../account/patient-account.page.scss',
  template: `
    <section class="sn-card sn-card--flat sn-section" aria-labelledby="cfg-expcats-title">
      <div class="sn-page-head">
        <h2 id="cfg-expcats-title">Categorías de gasto</h2>
        <button type="button" class="sn-btn sn-btn--gold" (click)="openEditor(null)">Nueva categoría de gasto</button>
      </div>
      @if (actionError(); as text) { <div class="sn-alert" role="alert">{{ text }}</div> }
      @switch (status()) {
        @case ('loading') { <sn-state kind="loading" message="Cargando categorías de gasto…" /> }
        @case ('error') { <sn-state kind="error" [message]="loadError()" (retry)="load()" /> }
        @default {
          @if (items().length === 0) {
            <sn-state kind="empty" message="No hay categorías de gasto configuradas. Hasta que registres al menos una no se podrán registrar gastos." />
          } @else {
            <ul class="fin-list">
              @for (c of items(); track c.id) {
                <li class="fin-row" data-test="expense-category-row">
                  <div class="fin-row__main">
                    <strong>{{ c.label }}</strong>
                    <span class="sn-hint">Código {{ c.code }}</span>
                    <sn-status-badge [label]="c.active ? 'Activa' : 'Inactiva'" [tone]="c.active ? 'ok' : 'muted'" />
                  </div>
                  <div class="sn-row-actions">
                    <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" (click)="openEditor(c)">Editar</button>
                    <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" [class.sn-btn--danger]="c.active" (click)="toggle(c)">
                      {{ c.active ? 'Desactivar' : 'Activar' }}
                    </button>
                  </div>
                </li>
              }
            </ul>
          }
        }
      }
    </section>

    @if (editor(); as e) {
      <sn-sheet [heading]="e.item ? 'Editar categoría de gasto' : 'Nueva categoría de gasto'" (closed)="editor.set(null)">
        @if (formError(); as text) { <div class="sn-alert" role="alert">{{ text }}</div> }
        <form [formGroup]="form" (ngSubmit)="save()" novalidate>
          @if (!e.item) {
            <div class="sn-field">
              <label for="ecat-code">Código</label>
              <input id="ecat-code" type="text" formControlName="code" maxlength="40" autocomplete="off" [attr.aria-invalid]="codeInvalid() ? 'true' : null" />
              @if (codeInvalid()) { <p class="sn-error">El código es obligatorio.</p> } @else { <p class="sn-hint">Identificador estable; no se puede cambiar después.</p> }
            </div>
          }
          <div class="sn-field">
            <label for="ecat-label">Nombre visible</label>
            <input id="ecat-label" type="text" formControlName="label" maxlength="80" autocomplete="off" [attr.aria-invalid]="labelInvalid() ? 'true' : null" />
            @if (labelInvalid()) { <p class="sn-error">El nombre es obligatorio.</p> }
          </div>
          <sn-sticky-actions>
            <button type="button" class="sn-btn sn-btn--ghost" (click)="editor.set(null)">Cancelar</button>
            <button type="submit" class="sn-btn sn-btn--gold" [disabled]="saving()">{{ saving() ? 'Guardando…' : 'Guardar' }}</button>
          </sn-sticky-actions>
        </form>
      </sn-sheet>
    }
  `,
})
export class ExpenseCategoriesComponent implements OnInit {
  private readonly api = inject(FinanceApi);
  private readonly fb = inject(FormBuilder);

  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly items = signal<ExpenseCategory[]>([]);
  protected readonly actionError = signal<string | null>(null);
  protected readonly editor = signal<{ item: ExpenseCategory | null } | null>(null);
  protected readonly saving = signal(false);
  protected readonly formError = signal<string | null>(null);
  protected readonly submitted = signal(false);
  protected readonly form = this.fb.nonNullable.group({
    code: ['', [Validators.maxLength(40)]],
    label: ['', [Validators.required, Validators.maxLength(80)]],
  });

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.status.set('loading');
    this.api.expenseCategories().subscribe({
      next: (items) => {
        this.items.set(items);
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudieron cargar las categorías de gasto.'));
        this.status.set('error');
      },
    });
  }

  protected openEditor(item: ExpenseCategory | null): void {
    this.form.reset({ code: item?.code ?? '', label: item?.label ?? '' });
    this.submitted.set(false);
    this.formError.set(null);
    this.editor.set({ item });
  }

  protected labelInvalid(): boolean {
    return this.submitted() && this.form.controls.label.invalid;
  }

  protected codeInvalid(): boolean {
    return this.submitted() && !this.editor()?.item && this.form.controls.code.value.trim() === '';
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
    (e.item
      ? this.api.updateExpenseCategory(e.item.id, { label: v.label.trim(), active: e.item.active })
      : this.api.createExpenseCategory({ code: v.code.trim(), label: v.label.trim() })
    ).subscribe({
      next: () => {
        this.saving.set(false);
        this.editor.set(null);
        this.load();
      },
      error: (err) => {
        this.saving.set(false);
        this.formError.set(errorMessage(err, 'No se pudo guardar la categoría de gasto.'));
      },
    });
  }

  protected toggle(c: ExpenseCategory): void {
    this.actionError.set(null);
    this.api.updateExpenseCategory(c.id, { label: c.label, active: !c.active }).subscribe({
      next: () => this.load(),
      error: (e) => this.actionError.set(errorMessage(e, 'No se pudo cambiar el estado de la categoría de gasto.')),
    });
  }
}
