import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { catchError, forkJoin, of } from 'rxjs';
import { SessionService } from '../../../core/auth/session.service';
import { IconComponent } from '../../../shared/ui/icon.component';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { errorMessage } from '../../../shared/util/http-errors';
import { formatMoney } from '../../../shared/util/money';
import { FinanceApi } from '../finance-api.service';
import { LabBalance, Laboratory, LaboratoryWithBalance } from '../finance-costs.models';

/**
 * Laboratorios (RF-112…116, CA-44/45). Cada laboratorio muestra tres cifras claramente separadas:
 * costo registrado (lo que se debe por los trabajos), pagado (dinero entregado) y pendiente. «Costo» no es «pagado» (S4).
 * Solo para quien tiene `finance:lab:read` (los costos no se muestran a nadie más).
 */
@Component({
  selector: 'app-laboratories-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [IconComponent, ReactiveFormsModule, RouterLink, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent],
  templateUrl: './laboratories.page.html',
  styleUrls: ['../account/patient-account.page.scss', '../finance.shared.scss'],
})
export class LaboratoriesPage implements OnInit {
  private readonly api = inject(FinanceApi);
  private readonly session = inject(SessionService);
  private readonly fb = inject(FormBuilder);

  protected readonly formatMoney = formatMoney;
  protected readonly canWrite = computed(() => {
    this.session.user();
    return this.session.hasPermission('finance:lab:write');
  });

  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly items = signal<LaboratoryWithBalance[]>([]);
  protected readonly actionError = signal<string | null>(null);

  protected readonly editor = signal<{ item: Laboratory | null } | null>(null);
  protected readonly saving = signal(false);
  protected readonly formError = signal<string | null>(null);
  protected readonly submitted = signal(false);
  protected readonly form = this.fb.nonNullable.group({
    name: ['', [Validators.required, Validators.maxLength(120)]],
    contact: ['', [Validators.maxLength(200)]],
  });

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.status.set('loading');
    this.api.laboratories().subscribe({
      next: (items) => {
        this.items.set(items);
        this.status.set('ready');
        this.fillMissingBalances(items);
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudieron cargar los laboratorios.'));
        this.status.set('error');
      },
    });
  }

  /** Si la lista no trae el saldo de un laboratorio, se consulta su saldo (el servidor lo calcula; aquí solo se muestra). */
  private fillMissingBalances(items: LaboratoryWithBalance[]): void {
    const missing = items.filter((l) => l.outstanding === undefined || l.outstanding === null);
    if (missing.length === 0) {
      return;
    }
    forkJoin(missing.map((l) => this.api.laboratoryBalance(l.id).pipe(catchError(() => of(null))))).subscribe((balances) => {
      const byId = new Map<string, LabBalance>();
      balances.forEach((b, i) => b && byId.set(missing[i].id, b));
      this.items.update((list) =>
        list.map((l) => {
          const b = byId.get(l.id);
          return b ? { ...l, costRegistered: b.costRegistered, paid: b.paid, outstanding: b.outstanding, unappliedPayments: b.unappliedPayments } : l;
        }),
      );
    });
  }

  protected openEditor(item: Laboratory | null): void {
    this.form.reset({ name: item?.name ?? '', contact: item?.contact ?? '' });
    this.submitted.set(false);
    this.formError.set(null);
    this.editor.set({ item });
  }

  protected nameInvalid(): boolean {
    return this.submitted() && this.form.controls.name.invalid;
  }

  protected save(): void {
    this.submitted.set(true);
    const e = this.editor();
    if (!e || this.form.invalid || this.saving()) {
      return;
    }
    const v = this.form.getRawValue();
    const body = { name: v.name.trim(), contact: v.contact.trim() || null };
    this.saving.set(true);
    this.formError.set(null);
    (e.item ? this.api.updateLaboratory(e.item.id, { ...body, active: e.item.active }) : this.api.createLaboratory(body)).subscribe({
      next: () => {
        this.saving.set(false);
        this.editor.set(null);
        this.load();
      },
      error: (err) => {
        this.saving.set(false);
        this.formError.set(errorMessage(err, 'No se pudo guardar el laboratorio.'));
      },
    });
  }

  protected toggle(l: Laboratory): void {
    this.actionError.set(null);
    this.api.updateLaboratory(l.id, { name: l.name, contact: l.contact ?? null, active: !l.active }).subscribe({
      next: () => this.load(),
      error: (e) => this.actionError.set(errorMessage(e, 'No se pudo cambiar el estado del laboratorio.')),
    });
  }
}
