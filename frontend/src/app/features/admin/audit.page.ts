import { HttpClient, HttpParams } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { Subscription } from 'rxjs';
import { PagerComponent } from '../../shared/ui/pager.component';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../shared/ui/status-badge.component';
import { formatDateTime } from '../../shared/util/format';
import { errorMessage } from '../../shared/util/http-errors';
import { AUDIT_EVENT_LABELS } from './audit-event-labels';

/** The `details` of an event are deliberately not part of this model: the screen never shows them. */
interface AuditEventRow {
  id: number;
  occurredAt: string;
  eventType: string;
  outcome: string;
  actorEmail: string | null;
  ipAddress: string | null;
}

interface AuditPageResponse {
  items: AuditEventRow[];
  page: number;
  totalElements: number;
  totalPages: number;
}

/** Read-only audit trail (`audit:read`). */
@Component({
  selector: 'app-audit-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, PagerComponent, StateMessageComponent, StatusBadgeComponent],
  template: `
    <header>
      <h1>Auditoría</h1>
      <p class="sn-hint">Acciones registradas en el sistema. Solo consulta.</p>
    </header>

    <form class="filters" [formGroup]="filters" (ngSubmit)="search(0)">
      <div class="sn-field">
        <label for="audit-type">Tipo de evento</label>
        <select id="audit-type" formControlName="eventType">
          <option value="">Todos</option>
          @for (type of types; track type.code) { <option [value]="type.code">{{ type.label }}</option> }
        </select>
      </div>
      <div class="sn-field">
        <label for="audit-actor">Usuario (correo)</label>
        <input id="audit-actor" type="search" formControlName="actor" autocomplete="off" />
      </div>
      <div class="sn-field">
        <label for="audit-from">Desde</label>
        <input id="audit-from" type="date" formControlName="from" />
      </div>
      <div class="sn-field">
        <label for="audit-to">Hasta</label>
        <input id="audit-to" type="date" formControlName="to" />
      </div>
      <button type="submit" class="sn-btn sn-btn--gold">Filtrar</button>
    </form>

    @switch (status()) {
      @case ('loading') { <sn-state kind="loading" message="Cargando eventos…" /> }
      @case ('error') { <sn-state kind="error" [message]="loadError()" (retry)="search(page())" /> }
      @default {
        @if (rows().length === 0) {
          <sn-state kind="empty" message="No hay eventos con estos filtros." />
        } @else {
          <p class="sn-hint" role="status">{{ total() }} eventos</p>
          <ul class="list">
            @for (e of rows(); track e.id) {
              <li>
                <span class="when">{{ formatDateTime(e.occurredAt) }}</span>
                <strong>{{ label(e.eventType) }}</strong>
                <span class="who">{{ e.actorEmail ?? 'Sin usuario' }}@if (e.ipAddress) { · {{ e.ipAddress }} }</span>
                @if (e.outcome === 'SUCCESS') { <sn-status-badge label="Correcto" tone="ok" /> }
                @else { <sn-status-badge label="Fallido" tone="warn" /> }
              </li>
            }
          </ul>
          <sn-pager [page]="page()" [totalPages]="totalPages()" (pageChange)="search($event)" />
        }
      }
    }
  `,
  styles: `
    .filters { display: grid; grid-template-columns: repeat(auto-fit, minmax(12rem, 1fr)); gap: var(--sn-space-3); align-items: end; margin-bottom: var(--sn-space-4); }
    .list { margin: 0 0 var(--sn-space-4); padding: 0; list-style: none; background: var(--sn-white); border: 1px solid var(--sn-border); border-radius: var(--sn-radius-lg); }
    li { display: flex; flex-wrap: wrap; align-items: center; gap: var(--sn-space-1) var(--sn-space-3); padding: var(--sn-space-3) var(--sn-space-4); }
    li + li { border-top: 1px solid var(--sn-border); }
    .when { font-variant-numeric: tabular-nums; }
    .who { flex: 1 1 14rem; color: var(--sn-text-muted); overflow-wrap: anywhere; }
  `,
})
export class AuditPage implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly destroyRef = inject(DestroyRef);
  private request?: Subscription;

  protected readonly formatDateTime = formatDateTime;
  protected readonly types = Object.entries(AUDIT_EVENT_LABELS)
    .map(([code, label]) => ({ code, label }))
    .sort((a, b) => a.label.localeCompare(b.label, 'es'));
  protected readonly filters = inject(FormBuilder).nonNullable.group({ eventType: '', actor: '', from: '', to: '' });
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly rows = signal<AuditEventRow[]>([]);
  protected readonly page = signal(0);
  protected readonly total = signal(0);
  protected readonly totalPages = signal(0);

  ngOnInit(): void {
    this.search(0);
  }

  protected label(code: string): string {
    return AUDIT_EVENT_LABELS[code] ?? code;
  }

  protected search(page: number): void {
    const { eventType, actor, from, to } = this.filters.getRawValue();
    let params = new HttpParams().set('page', page).set('size', 20);
    if (eventType) params = params.set('eventType', eventType);
    if (actor.trim()) params = params.set('actor', actor.trim());
    if (from) params = params.set('from', dayStart(from, 0));
    if (to) params = params.set('to', dayStart(to, 1));
    this.page.set(page);
    this.status.set('loading');
    // A slower earlier answer must not replace the one for the current filters.
    this.request?.unsubscribe();
    this.request = this.http
      .get<AuditPageResponse>('/api/admin/audit-events', { params })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (r) => {
          this.rows.set(r.items);
          this.total.set(r.totalElements);
          this.totalPages.set(r.totalPages);
          this.status.set('ready');
        },
        error: (e) => {
          this.loadError.set(errorMessage(e, 'No se pudo cargar la auditoría.'));
          this.status.set('error');
        },
      });
  }
}

/** Start of a calendar day of the clinic (Colombia, UTC-5 all year), optionally some days later. */
function dayStart(date: string, plusDays: number): string {
  const day = new Date(`${date}T00:00:00-05:00`);
  day.setUTCDate(day.getUTCDate() + plusDays);
  return day.toISOString();
}
