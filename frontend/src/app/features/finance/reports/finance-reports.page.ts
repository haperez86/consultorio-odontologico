import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormBuilder, FormControl, ReactiveFormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { SessionService } from '../../../core/auth/session.service';
import { PatientsApi } from '../../patients/patients-api.service';
import { PatientSummary } from '../../patients/patient.models';
import { FinanceApi } from '../finance-api.service';
import { ORDER_STATUS_LABELS, orderStatusLabel } from '../finance-labels';
import { OrderStatus, OrderView, PaymentMethod } from '../finance.models';
import { FilterBarComponent } from '../../../shared/ui/filter-bar.component';
import { IconComponent } from '../../../shared/ui/icon.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { TabsComponent } from '../../../shared/ui/tabs.component';
import { formatDate } from '../../../shared/util/format';
import { errorMessage } from '../../../shared/util/http-errors';
import { formatMoney } from '../../../shared/util/money';
import { todayInClinic } from '../payment-form.component';
import { FinanceReportsApi, exportFileName } from './finance-reports-api.service';
import {
  CashMovementsReport,
  ExpensesByCategoryReport,
  LaboratoriesReport,
  OrdersReport,
  ReceivablesReport,
  ReportFilter,
  ReportKind,
  ReportSummary,
} from './finance-reports.models';

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

type Status = 'idle' | 'loading' | 'ready' | 'error';

interface Tab { kind: ReportKind; label: string; visible: boolean }

/** Mensaje de la exportación: 403 y 422 tienen texto propio; el resto usa el `detail` del servidor. */
export function exportErrorMessage(error: unknown): string {
  if (error instanceof HttpErrorResponse) {
    if (error.status === 403) {
      return 'No tienes permiso para exportar este reporte.';
    }
    if (error.status === 422) {
      return 'No se pudo exportar: revisa los filtros (por ejemplo, que la fecha final no sea anterior a la inicial).';
    }
  }
  return errorMessage(error, 'No se pudo exportar el reporte. Inténtalo de nuevo.');
}

/**
 * Reportes financieros (F5). Distingue siempre lo acordado (acumulado, no es dinero recibido) de los movimientos
 * efectivos de dinero del período; la cifra final se llama «resultado de caja», nunca utilidad.
 * Los permisos de sesión solo mejoran la experiencia: el backend decide.
 */
@Component({
  selector: 'app-finance-reports-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [FilterBarComponent, TabsComponent, IconComponent, ReactiveFormsModule, RouterLink, StateMessageComponent],
  templateUrl: './finance-reports.page.html',
  styleUrls: ['../finance.shared.scss', './finance-reports.page.scss'],
})
export class FinanceReportsPage implements OnInit {
  private readonly api = inject(FinanceReportsApi);
  private readonly session = inject(SessionService);
  private readonly fb = inject(FormBuilder);
  private readonly patientsApi = inject(PatientsApi);
  private readonly financeApi = inject(FinanceApi);

  protected readonly formatMoney = formatMoney;
  protected readonly formatDate = formatDate;

  protected readonly filter = this.fb.nonNullable.group({
    from: [`${todayInClinic().slice(0, 8)}01`],
    to: [todayInClinic()],
    status: [''],
    orderId: [''],
    method: [''],
  });

  protected readonly orderStatuses = Object.keys(ORDER_STATUS_LABELS) as OrderStatus[];
  protected readonly statusLabel = orderStatusLabel;

  // Paciente: búsqueda por nombre/documento; el filtro envía solo el UUID.
  protected readonly patientQuery = new FormControl('', { nonNullable: true });
  protected readonly patient = signal<{ id: string; name: string } | null>(null);
  protected readonly patientResults = signal<PatientSummary[]>([]);
  protected readonly patientSearchError = signal<string | null>(null);
  protected readonly patientSearched = signal(false);
  protected readonly patientOrders = signal<OrderView[]>([]);
  protected readonly methods = signal<PaymentMethod[]>([]);
  protected readonly filterError = signal<string | null>(null);

  protected readonly perms = computed(() => {
    this.session.user();
    return {
      export: this.session.hasPermission('finance:report:export'),
      receivables: this.session.hasPermission('finance:report:receivables'),
      labs: this.session.hasPermission('finance:lab:read'),
    };
  });
  protected readonly tabs = computed<Tab[]>(() => [
    { kind: 'summary', label: 'Resumen', visible: true },
    { kind: 'cash-movements', label: 'Libro de caja', visible: true },
    { kind: 'expenses-by-category', label: 'Gastos por categoría', visible: true },
    { kind: 'laboratories', label: 'Laboratorios', visible: this.perms().labs },
    { kind: 'orders', label: 'Órdenes', visible: true },
    { kind: 'receivables', label: 'Cartera', visible: this.perms().receivables },
  ]);

  protected readonly visibleTabs = computed(() => this.tabs().filter((t) => t.visible).map((t) => ({ id: t.kind, label: t.label })));

  protected readonly active = signal<ReportKind>('summary');
  /** Filtros aplicados que difieren de los iniciales (mes en curso y sin más condiciones). */
  protected readonly activeFilters = signal(0);
  protected readonly status = signal<Status>('idle');
  protected readonly loadError = signal('');
  protected readonly exporting = signal(false);
  protected readonly exportError = signal<string | null>(null);
  protected readonly exportOk = signal<string | null>(null);

  protected readonly summary = signal<ReportSummary | null>(null);
  protected readonly cash = signal<CashMovementsReport | null>(null);
  protected readonly expenses = signal<ExpensesByCategoryReport | null>(null);
  protected readonly labs = signal<LaboratoriesReport | null>(null);
  protected readonly orders = signal<OrdersReport | null>(null);
  protected readonly receivables = signal<ReceivablesReport | null>(null);

  protected readonly rangeInvalid = computed(() => {
    this.filterTick();
    const { from, to } = this.filter.getRawValue();
    return !!from && !!to && to < from;
  });
  private readonly filterTick = signal(0);

  ngOnInit(): void {
    this.filter.controls.orderId.disable({ emitEvent: false });
    this.filter.valueChanges.subscribe(() => this.filterTick.update((n) => n + 1));
    this.load();
  }

  protected select(kind: ReportKind): void {
    this.active.set(kind);
    this.filterError.set(null);
    if (kind === 'cash-movements' && this.methods().length === 0) {
      this.financeApi.paymentMethods().subscribe({ next: (m) => this.methods.set(m), error: () => this.methods.set([]) });
    }
    this.load();
  }

  protected apply(): void {
    if (!this.rangeInvalid()) {
      this.load();
    }
  }

  protected searchPatients(): void {
    const q = this.patientQuery.value.trim();
    if (q.length < 2) {
      this.patientSearchError.set('Escribe al menos 2 caracteres del nombre o documento.');
      return;
    }
    this.patientSearchError.set(null);
    this.patientsApi.list({ q, size: 8 }).subscribe({
      next: (page) => {
        this.patientResults.set(page.items);
        this.patientSearched.set(true);
      },
      error: (e) => this.patientSearchError.set(errorMessage(e, 'No se pudo buscar pacientes.')),
    });
  }

  protected pickPatient(p: PatientSummary): void {
    this.patient.set({ id: p.id, name: `${p.firstName} ${p.lastName}` });
    this.patientResults.set([]);
    this.patientSearched.set(false);
    this.patientQuery.setValue('');
    this.filter.controls.orderId.setValue('');
    this.patientOrders.set([]);
    this.filter.controls.orderId.enable();
    this.financeApi.listOrders({ patientId: p.id }).subscribe({ next: (o) => this.patientOrders.set(o), error: () => this.patientOrders.set([]) });
  }

  protected clearPatient(): void {
    this.patient.set(null);
    this.patientOrders.set([]);
    this.filter.controls.orderId.setValue('');
    this.filter.controls.orderId.disable();
  }

  /** Validación local antes de llamar: los identificadores deben ser UUID. */
  private invalidFilter(filter: ReportFilter): string | null {
    const bad = (v: string | undefined) => !!v && !UUID.test(v);
    if (bad(filter.patientId)) {
      return 'Paciente no válido: búscalo y selecciónalo de la lista.';
    }
    if (bad(filter.orderId)) {
      return 'Orden no válida: selecciónala de la lista.';
    }
    if (bad(filter.method)) {
      return 'Medio de pago no válido: selecciónalo de la lista.';
    }
    return null;
  }

  protected clear(): void {
    this.clearPatient();
    this.patientResults.set([]);
    this.patientQuery.setValue('');
    this.filter.reset({ from: `${todayInClinic().slice(0, 8)}01`, to: todayInClinic(), status: '', orderId: '', method: '' });
    this.load();
  }

  protected currentFilter(): ReportFilter {
    const v = this.filter.getRawValue();
    const kind = this.active();
    const filter: ReportFilter = {};
    if (kind === 'receivables') {
      filter.asOf = v.to || undefined;
      return filter;
    }
    filter.from = v.from || undefined;
    filter.to = v.to || undefined;
    if (kind === 'summary' || kind === 'orders') {
      filter.patientId = this.patient()?.id;
    }
    if (kind === 'summary') {
      filter.orderId = v.orderId || undefined;
    }
    if (kind === 'cash-movements') {
      filter.method = v.method || undefined;
    }
    if (kind === 'orders') {
      filter.status = v.status.trim() || undefined;
    }
    return filter;
  }

  private countActive(f: ReportFilter): number {
    const today = todayInClinic();
    const dates = this.active() === 'receivables' ? [f.asOf !== today] : [f.from !== `${today.slice(0, 8)}01`, f.to !== today];
    return [...dates, f.patientId, f.orderId, f.method, f.status].filter(Boolean).length;
  }

  protected load(): void {
    const filter = this.currentFilter();
    const invalid = this.invalidFilter(filter);
    this.filterError.set(invalid);
    if (invalid) {
      return;
    }
    this.activeFilters.set(this.countActive(filter));
    this.status.set('loading');
    this.exportError.set(null);
    this.exportOk.set(null);
    const fail = (e: unknown) => {
      this.loadError.set(errorMessage(e, 'No se pudo cargar el reporte. Inténtalo de nuevo.'));
      this.status.set('error');
    };
    const done = <T>(target: { set(v: T): void }) => (data: T) => {
      target.set(data);
      this.status.set('ready');
    };
    switch (this.active()) {
      case 'summary':
        this.api.summary(filter).subscribe({ next: done(this.summary), error: fail });
        break;
      case 'cash-movements':
        this.api.cashMovements(filter).subscribe({ next: done(this.cash), error: fail });
        break;
      case 'expenses-by-category':
        this.api.expensesByCategory(filter).subscribe({ next: done(this.expenses), error: fail });
        break;
      case 'laboratories':
        this.api.laboratories(filter).subscribe({ next: done(this.labs), error: fail });
        break;
      case 'orders':
        this.api.orders(filter).subscribe({ next: done(this.orders), error: fail });
        break;
      case 'receivables':
        this.api.receivables(filter).subscribe({ next: done(this.receivables), error: fail });
        break;
    }
  }

  /** Descarga el `.xlsx` del reporte activo con los filtros aplicados. */
  protected exportCurrent(): void {
    const kind = this.active();
    const filter = this.currentFilter();
    const invalid = this.invalidFilter(filter);
    this.filterError.set(invalid);
    if (invalid) {
      return;
    }
    this.exporting.set(true);
    this.exportError.set(null);
    this.exportOk.set(null);
    this.api.export(kind, filter).subscribe({
      next: (response) => {
        const blob = response.body;
        if (blob) {
          const name = exportFileName(kind, filter);
          const url = URL.createObjectURL(blob);
          const link = document.createElement('a');
          link.href = url;
          link.download = name;
          link.click();
          URL.revokeObjectURL(url);
          this.exportOk.set(`Se descargó «${name}».`);
        }
        this.exporting.set(false);
      },
      error: (e) => {
        this.exportError.set(exportErrorMessage(e));
        this.exporting.set(false);
      },
    });
  }

  protected emptyRows(rows: readonly unknown[] | undefined): boolean {
    return !rows || rows.length === 0;
  }
}
