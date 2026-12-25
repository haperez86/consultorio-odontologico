import { ChangeDetectionStrategy, Component, DestroyRef, ElementRef, Injector, OnInit, afterNextRender, computed, inject, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationStart, Router, RouterLink } from '@angular/router';
import { Subject, Subscription, debounceTime } from 'rxjs';
import { SessionService } from '../../core/auth/session.service';
import { FilterBarComponent } from '../../shared/ui/filter-bar.component';
import { IconComponent } from '../../shared/ui/icon.component';
import { PagerComponent } from '../../shared/ui/pager.component';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../shared/ui/status-badge.component';
import { errorMessage } from '../../shared/util/http-errors';
import { PatientListContext } from './patient-list-context.service';
import { PageResponse, PatientSummary, StatusFilter } from './patient.models';
import { PatientsApi } from './patients-api.service';

const STATUS_WORDS: Record<StatusFilter, { one: string; many: string; label: string }> = {
  ACTIVE: { one: ' activo', many: ' activos', label: 'Activos' },
  INACTIVE: { one: ' inactivo', many: ' inactivos', label: 'Inactivos' },
  ALL: { one: '', many: '', label: 'Todos' },
};

/**
 * Lista de pacientes (S1): búsqueda con espera, filtro de estado y paginación, en filas continuas en todos los anchos.
 * Solo se muestran insignias de excepción (inactivo, menor sin representante). La consulta del listado no se audita.
 * `PatientListContext` conserva búsqueda, filtro y página al volver; nada de eso va en la dirección.
 */
@Component({
  selector: 'app-patient-list-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [FilterBarComponent, IconComponent, RouterLink, PagerComponent, StateMessageComponent, StatusBadgeComponent],
  templateUrl: './patient-list.page.html',
  styleUrl: './patient-list.page.scss',
})
export class PatientListPage implements OnInit {
  private readonly api = inject(PatientsApi);
  private readonly session = inject(SessionService);
  private readonly context = inject(PatientListContext);
  private readonly injector = inject(Injector);
  private readonly typed$ = new Subject<void>();
  private readonly searchBox = viewChild.required<ElementRef<HTMLInputElement>>('searchBox');
  private request: Subscription | null = null;
  private scrollTo = 0;

  protected readonly canWrite = computed(() => {
    this.session.user();
    return this.session.hasPermission('patient:write');
  });
  /** Lo escrito en el campo; `q` es lo último que se consultó. */
  protected readonly text = signal('');
  protected readonly q = signal('');
  protected readonly statusFilter = signal<StatusFilter>('ACTIVE');
  protected readonly statusLabel = computed(() => STATUS_WORDS[this.statusFilter()].label);
  protected readonly filtered = computed(() => this.q() !== '' || this.statusFilter() !== 'ACTIVE');
  protected readonly page = signal(0);
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  /** Durante una consulta se conservan los resultados anteriores, atenuados. */
  protected readonly result = signal<PageResponse<PatientSummary> | null>(null);

  protected readonly summary = computed(() => {
    const res = this.result();
    if (!res || res.items.length === 0) {
      return '';
    }
    if (this.status() === 'loading') {
      return 'Buscando…';
    }
    const n = res.totalElements;
    const words = STATUS_WORDS[this.statusFilter()];
    const state = n === 1 ? words.one : words.many;
    return this.q() ? `${n} ${n === 1 ? 'paciente' : 'pacientes'}${state} para «${this.q()}»` : `${n} ${n === 1 ? 'paciente' : 'pacientes'}${state}`;
  });
  protected readonly emptyState = computed(() => {
    if (!this.filtered()) {
      return { message: 'Aún no hay pacientes activos.', reason: 'Cuando registres uno, aparecerá aquí.' };
    }
    if (!this.q()) {
      return this.statusFilter() === 'INACTIVE'
        ? { message: 'No hay pacientes inactivos.', reason: 'Quita el filtro para ver los pacientes activos.' }
        : { message: 'Aún no hay pacientes registrados.', reason: '' };
    }
    const where = { ACTIVE: ' entre los activos', INACTIVE: ' entre los inactivos', ALL: '' }[this.statusFilter()];
    const hint = this.statusFilter() === 'ALL' ? '' : ' También puedes buscar en todos los estados.';
    return { message: `No hay coincidencias para «${this.q()}»${where}.`, reason: `Revisa el nombre o el documento.${hint}` };
  });

  constructor() {
    // Aquí y no en ngOnInit: hace falta la navegación en curso para saber desde dónde se llega.
    const view = this.context.open();
    this.text.set(view.q);
    this.statusFilter.set(view.status);
    this.page.set(view.page);
    this.scrollTo = view.scroll;

    this.typed$.pipe(debounceTime(300), takeUntilDestroyed()).subscribe(() => {
      // Si el filtro ya aplicó este texto, o solo cambiaron espacios, no se repite la consulta.
      if (this.text().trim() !== this.q()) {
        this.load(0);
      }
    });
    // Al destruirse la pantalla ya es tarde: sin las filas, el navegador vuelve arriba.
    inject(Router)
      .events.pipe(takeUntilDestroyed())
      .subscribe((e) => {
        if (e instanceof NavigationStart) {
          this.context.save({ scroll: window.scrollY });
        }
      });
    inject(DestroyRef).onDestroy(() => this.request?.unsubscribe());
  }

  ngOnInit(): void {
    this.load();
  }

  protected onSearch(value: string): void {
    this.text.set(value);
    this.typed$.next();
  }

  protected clearSearch(): void {
    this.text.set('');
    this.load(0);
    this.searchBox().nativeElement.focus();
  }

  protected setStatus(value: string): void {
    this.statusFilter.set(value as StatusFilter);
    this.load(0);
  }

  protected clearFilters(): void {
    this.text.set('');
    this.setStatus('ACTIVE');
  }

  protected goTo(page: number): void {
    this.load(page);
    window.scrollTo(0, 0);
  }

  /** Única consulta de la pantalla: aplica el texto, el estado y la página vigentes y cancela la anterior. */
  protected load(page = this.page()): void {
    this.request?.unsubscribe();
    this.q.set(this.text().trim());
    this.page.set(page);
    this.context.save({ q: this.q(), status: this.statusFilter(), page });
    this.status.set('loading');
    this.request = this.api.list({ q: this.q(), status: this.statusFilter(), page, size: 20 }).subscribe({
      next: (res) => {
        if (res.items.length === 0 && page > 0 && res.totalElements > 0) {
          this.load(Math.max(0, res.totalPages - 1)); // la página guardada ya no existe
          return;
        }
        this.result.set(res);
        this.status.set('ready');
        this.restoreScroll();
      },
      error: (e) => {
        this.result.set(null);
        this.loadError.set(errorMessage(e, 'No se pudo cargar la lista de pacientes.'));
        this.status.set('error');
      },
    });
  }

  private restoreScroll(): void {
    const top = this.scrollTo;
    this.scrollTo = 0;
    if (top > 0) {
      afterNextRender(() => window.scrollTo(0, top), { injector: this.injector });
    }
  }
}
