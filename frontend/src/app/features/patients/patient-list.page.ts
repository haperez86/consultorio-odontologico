import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { Subject, Subscription, debounceTime, distinctUntilChanged } from 'rxjs';
import { SessionService } from '../../core/auth/session.service';
import { PagerComponent } from '../../shared/ui/pager.component';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../shared/ui/status-badge.component';
import { errorMessage } from '../../shared/util/http-errors';
import { formatDate } from '../../shared/util/format';
import { PageResponse, PatientSummary, StatusFilter } from './patient.models';
import { PatientsApi } from './patients-api.service';

/**
 * Lista de pacientes (S1): búsqueda con debounce, filtro de estado y paginación.
 * Tarjetas en móvil (< 768 px), tabla en tablet/escritorio. La consulta del listado no se audita.
 */
@Component({
  selector: 'app-patient-list-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, PagerComponent, StateMessageComponent, StatusBadgeComponent],
  templateUrl: './patient-list.page.html',
})
export class PatientListPage implements OnInit {
  private readonly api = inject(PatientsApi);
  private readonly session = inject(SessionService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly search$ = new Subject<string>();
  private request: Subscription | null = null;

  protected readonly canWrite = computed(() => {
    this.session.user();
    return this.session.hasPermission('patient:write');
  });
  protected readonly q = signal('');
  protected readonly statusFilter = signal<StatusFilter>('ACTIVE');
  protected readonly page = signal(0);
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly result = signal<PageResponse<PatientSummary> | null>(null);
  protected readonly formatDate = formatDate;

  constructor() {
    this.search$
      .pipe(debounceTime(300), distinctUntilChanged(), takeUntilDestroyed(this.destroyRef))
      .subscribe((value) => {
        this.q.set(value);
        this.page.set(0);
        this.load();
      });
  }

  ngOnInit(): void {
    this.load();
  }

  protected onSearch(value: string): void {
    this.search$.next(value);
  }

  protected setStatus(value: string): void {
    this.statusFilter.set(value as StatusFilter);
    this.page.set(0);
    this.load();
  }

  protected goTo(page: number): void {
    this.page.set(page);
    this.load();
  }

  protected load(): void {
    this.request?.unsubscribe();
    this.status.set('loading');
    this.request = this.api
      .list({ q: this.q(), status: this.statusFilter(), page: this.page(), size: 20 })
      .subscribe({
        next: (res) => {
          this.result.set(res);
          this.status.set('ready');
        },
        error: (e) => {
          this.loadError.set(errorMessage(e, 'No se pudo cargar la lista de pacientes.'));
          this.status.set('error');
        },
      });
  }
}
