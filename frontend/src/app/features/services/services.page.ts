import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { SessionService } from '../../core/auth/session.service';
import { SheetComponent } from '../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';
import { errorMessage } from '../../shared/util/http-errors';
import { formatMoney } from '../../shared/util/money';
import { ServiceTariffsComponent } from './service-tariffs.component';
import { PRICE_TYPE_LABELS, PriceType, ServiceRequest, ServiceResponse } from './service.models';
import { ServicesApi } from './services-api.service';

type Filter = 'active' | 'inactive' | 'all';

/**
 * Catálogo de servicios (S5). Tarjetas en móvil, tabla desde 768 px.
 * El precio solo se muestra si llega `referencePrice` o el usuario puede administrar;
 * alta/edición/activación solo con `service:manage` (UX; el backend autoriza).
 */
@Component({
  selector: 'app-services-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent, ServiceTariffsComponent],
  templateUrl: './services.page.html',
  /* En tablet la tabla de siete columnas no cabe: tarjetas en cuadrícula hasta 1024 px. */
  styles: `
    @media (max-width: 1199px) {
      .sn-cards { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(20rem, 100%), 1fr)); }
      .sn-table-wrap { display: none; }
    }
    @media (min-width: 1200px) { .sn-cards { display: none; } }
    .svc-table .sn-na { font-size: var(--sn-fs-sm); white-space: nowrap; }
    .svc-table td, .svc-table th { padding-inline: var(--sn-space-2); }
    .svc-table .sn-table--compact tbody th { min-width: 12rem; }
    .svc-table .sn-table--compact .col-actions { width: 1%; min-width: 0; white-space: nowrap; }
    .svc-table .sn-table__actions { flex-wrap: nowrap; gap: var(--sn-space-2); }
    .svc-table .sn-btn--danger { border-color: transparent; }
    .svc-card { display: grid; gap: var(--sn-space-2); }
    .svc-card h2 { margin: 0; }
    .svc-card p { margin: 0; }
    .svc-card__facts p { display: grid; gap: 0.125rem; font-size: var(--sn-fs-sm); color: var(--sn-text-muted); }
    .svc-card__facts strong { font-size: var(--sn-fs-base); color: var(--sn-text); }
    .svc-card__top { display: flex; align-items: flex-start; justify-content: space-between; gap: var(--sn-space-3); }
    .svc-card__facts { display: grid; grid-template-columns: repeat(auto-fit, minmax(9rem, 1fr)); gap: var(--sn-space-2) var(--sn-space-4); margin: 0; padding-top: var(--sn-space-2); border-top: 1px solid var(--sn-border); }
    .svc-card__actions { margin-top: var(--sn-space-2); padding-top: var(--sn-space-3); border-top: 1px solid var(--sn-border); }
  `,
})
export class ServicesPage implements OnInit {
  private readonly api = inject(ServicesApi);
  private readonly session = inject(SessionService);
  private readonly fb = inject(FormBuilder);

  protected readonly priceTypes = Object.entries(PRICE_TYPE_LABELS) as [PriceType, string][];
  protected readonly priceTypeLabels = PRICE_TYPE_LABELS;

  protected readonly canManage = computed(() => {
    this.session.user();
    return this.session.hasPermission('service:manage');
  });
  /** Tarifas con historial (módulo financiero): visibles con `finance:read`; propuesta/validación según permiso (el backend autoriza). */
  protected readonly showTariffs = computed(() => {
    this.session.user();
    return this.session.hasPermission('finance:read');
  });
  protected readonly tariffsFor = signal<ServiceResponse | null>(null);
  protected readonly formatMoney = formatMoney;
  protected readonly filter = signal<Filter>('active');
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly services = signal<ServiceResponse[]>([]);
  protected readonly showPrice = computed(
    () => this.canManage() || this.services().some((s) => s.referencePrice !== null),
  );

  protected readonly formOpen = signal(false);
  protected readonly editing = signal<ServiceResponse | null>(null);
  protected readonly saving = signal(false);
  protected readonly formError = signal<string | null>(null);
  protected readonly confirmDeactivate = signal<ServiceResponse | null>(null);
  protected readonly actionError = signal<string | null>(null);

  protected readonly form = this.fb.group({
    name: this.fb.nonNullable.control('', [Validators.required, Validators.maxLength(120)]),
    category: this.fb.nonNullable.control('', [Validators.maxLength(60)]),
    description: this.fb.nonNullable.control('', [Validators.maxLength(500)]),
    suggestedDurationMinutes: this.fb.control<number | null>(null, [Validators.min(5), Validators.max(480)]),
    priceType: this.fb.nonNullable.control<PriceType | ''>(''),
    referencePrice: this.fb.control<number | null>(null, [Validators.min(0)]),
  });

  ngOnInit(): void {
    this.load();
  }

  protected setFilter(value: string): void {
    this.filter.set(value as Filter);
    this.load();
  }

  protected load(): void {
    this.status.set('loading');
    const f = this.filter();
    this.api.list(f === 'all' ? undefined : f === 'active').subscribe({
      next: (list) => {
        this.services.set(list);
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudo cargar el catálogo de servicios.'));
        this.status.set('error');
      },
    });
  }

  protected openCreate(): void {
    this.editing.set(null);
    this.form.reset({ name: '', category: '', description: '', suggestedDurationMinutes: null, priceType: '', referencePrice: null });
    this.formError.set(null);
    this.formOpen.set(true);
  }

  protected openEdit(service: ServiceResponse): void {
    this.editing.set(service);
    this.form.reset({
      name: service.name,
      category: service.category ?? '',
      description: service.description ?? '',
      suggestedDurationMinutes: service.suggestedDurationMinutes,
      priceType: service.priceType ?? '',
      referencePrice: service.referencePrice,
    });
    this.formError.set(null);
    this.formOpen.set(true);
  }

  protected closeForm(): void {
    this.formOpen.set(false);
  }

  protected save(): void {
    this.form.markAllAsTouched();
    if (this.form.invalid || this.saving()) {
      return;
    }
    const v = this.form.getRawValue();
    const body: ServiceRequest = {
      name: v.name.trim(),
      description: v.description.trim() || null,
      category: v.category.trim() || null,
      suggestedDurationMinutes: v.suggestedDurationMinutes ?? null,
      priceType: v.priceType === '' ? null : v.priceType,
      referencePrice: v.referencePrice ?? null,
    };
    this.saving.set(true);
    this.formError.set(null);
    const current = this.editing();
    const call = current ? this.api.update(current.id, body) : this.api.create(body);
    call.subscribe({
      next: () => {
        this.saving.set(false);
        this.formOpen.set(false);
        this.load();
      },
      error: (e) => {
        this.saving.set(false);
        this.formError.set(errorMessage(e, 'No se pudo guardar el servicio.'));
      },
    });
  }

  protected askDeactivate(service: ServiceResponse): void {
    this.actionError.set(null);
    this.confirmDeactivate.set(service);
  }

  protected deactivate(): void {
    const s = this.confirmDeactivate();
    if (!s) {
      return;
    }
    this.api.deactivate(s.id).subscribe({
      next: () => {
        this.confirmDeactivate.set(null);
        this.load();
      },
      error: (e) => {
        this.confirmDeactivate.set(null);
        this.actionError.set(errorMessage(e, 'No se pudo desactivar el servicio.'));
      },
    });
  }

  protected activate(service: ServiceResponse): void {
    this.actionError.set(null);
    this.api.activate(service.id).subscribe({
      next: () => this.load(),
      error: (e) => this.actionError.set(errorMessage(e, 'No se pudo activar el servicio.')),
    });
  }

  protected duration(s: ServiceResponse): string {
    return s.suggestedDurationMinutes === null ? 'Sin definir' : `${s.suggestedDurationMinutes} min`;
  }

  /** Precio de referencia tal como llega; sin símbolo de moneda (la moneda no está definida). */
  protected price(s: ServiceResponse): string {
    if (s.referencePrice === null) {
      return 'Sin definir';
    }
    const amount = new Intl.NumberFormat('es-CO', { maximumFractionDigits: 2 }).format(s.referencePrice);
    return s.priceType ? `${PRICE_TYPE_LABELS[s.priceType]}: ${amount}` : amount;
  }

  protected fieldError(name: 'name' | 'category' | 'description' | 'suggestedDurationMinutes' | 'referencePrice'): string | null {
    const c = this.form.controls[name];
    if (!c.touched || c.valid) {
      return null;
    }
    if (c.hasError('required')) {
      return 'Este campo es obligatorio.';
    }
    if (c.hasError('maxlength')) {
      return 'El texto es demasiado largo.';
    }
    if (name === 'suggestedDurationMinutes') {
      return 'Indica una duración entre 5 y 480 minutos.';
    }
    return 'Indica un valor válido (0 o mayor).';
  }
}
