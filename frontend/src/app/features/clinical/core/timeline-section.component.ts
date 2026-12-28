import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subscription } from 'rxjs';
import { PagerComponent } from '../../../shared/ui/pager.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { formatDay, formatTime } from '../../../shared/util/format';
import { ClinicalRecordApi } from '../clinical-record.api';
import { PageResponse, TIMELINE_TYPE_LABELS, TimelineItem, TimelineType } from '../clinical-record.models';
import { clinicalError } from './clinical-errors';
import type { ClinicalSection, RecordTarget } from './clinical-record.page';
import { ODONTOGRAM_ENABLED } from './odontogram-feature';

const PAGE_SIZE = 20;
const TYPES = Object.keys(TIMELINE_TYPE_LABELS) as TimelineType[];

/** Section that shows each type of entry. The API does not identify the exact record, so the link goes to the section. */
const SECTION_OF: Partial<Record<TimelineType, { section: ClinicalSection; label: string }>> = {
  ANAMNESIS: { section: 'anamnesis', label: 'Ir a Anamnesis' },
  ALLERGY: { section: 'anamnesis', label: 'Ir a Anamnesis' },
  MEDICATION: { section: 'anamnesis', label: 'Ir a Anamnesis' },
  FINDING: { section: 'odontograma', label: 'Ir a Odontograma' },
  DIAGNOSIS: { section: 'diagnosticos', label: 'Ir a Diagnósticos' },
  PLAN: { section: 'plan', label: 'Ir a Plan' },
  PLAN_EVENT: { section: 'plan', label: 'Ir a Plan' },
};

/** Where an entry can be opened; null when the API does not say what it belongs to, and then no link is offered. */
function destination(it: TimelineItem, odontogram: boolean): (RecordTarget & { label: string }) | null {
  const encounterId = it.type === 'ENCOUNTER' ? (it.refId ?? it.encounterId) : it.type === 'ADDENDUM' ? it.encounterId : null;
  return encounterId ? { section: 'atenciones', encounterId, label: 'Ver atención' } : (it.type === 'FINDING' && !odontogram ? null : (SECTION_OF[it.type] ?? null));
}

/** Chronological view of the record (RF-029/S9): grouped by day, newest first, filterable by entry type and paginated. */
@Component({
  selector: 'sn-timeline-section',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [PagerComponent, StateMessageComponent],
  template: `
    <section class="sn-card sn-card--flat sn-section" aria-labelledby="timeline-title">
      <h2 id="timeline-title">Línea de tiempo</h2>
      <details class="filters">
        <summary>Filtrar por tipo{{ selected().length > 0 ? ' (' + selected().length + ')' : '' }}</summary>
        <fieldset class="sn-fieldset">
          <legend>Mostrar solo</legend>
          @for (t of types; track t) {
            <label class="filters__item">
              <input type="checkbox" [checked]="selected().includes(t)" (change)="toggle(t)" />
              {{ labels[t] }}
            </label>
          }
        </fieldset>
      </details>
      <div class="found">
        <p role="status" data-testid="timeline-count">{{ status() === 'ready' ? count() : '' }}</p>
        @if (selected().length > 0) {
          <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" (click)="clear()">Quitar filtros</button>
        }
      </div>
      @switch (status()) {
        @case ('loading') { <sn-state kind="loading" message="Cargando línea de tiempo…" /> }
        @case ('error') { <sn-state kind="error" [message]="loadError()" (retry)="load()" /> }
        @default {
          @if (page()?.items?.length) {
            @for (day of days(); track $index) {
              <h3 class="tl__day">{{ day.date }}</h3>
              <ol class="tl">
                @for (it of day.items; track $index) {
                  <li class="tl__item">
                    <div class="tl__text">
                      <p class="tl__title">{{ it.title }}</p>
                      <p class="sn-hint"><span class="tl__type">{{ labels[it.type] }}</span> · {{ formatTime(it.at) }}@if (it.author) { · {{ it.author.displayName }} }</p>
                    </div>
                    @if (it.target; as target) {
                      <button type="button" class="sn-btn sn-btn--text" [attr.aria-label]="target.label + ': ' + it.title + ', ' + day.date"
                        (click)="navigate.emit(target)">{{ target.label }}</button>
                    }
                  </li>
                }
              </ol>
            }
            @if (page()!.totalPages > 1) {
              <sn-pager [page]="page()!.page" [totalPages]="page()!.totalPages" (pageChange)="go($event)" />
            }
          } @else {
            <sn-state kind="empty" [message]="selected().length > 0 ? 'No hay movimientos para mostrar con estos filtros.' : 'Aún no hay movimientos en esta historia.'" />
          }
        }
      }
    </section>
  `,
  styles: `
    .filters { border: 1px solid var(--sn-border); border-radius: var(--sn-radius); }
    summary { display: flex; align-items: center; min-height: 44px; padding: 0 var(--sn-space-3); font-weight: 600; cursor: pointer; }
    summary::before { content: '▸'; margin-right: var(--sn-space-2); }
    .filters[open] summary::before { content: '▾'; }
    fieldset { display: flex; flex-wrap: wrap; gap: var(--sn-space-1) var(--sn-space-4); margin: 0 var(--sn-space-3) var(--sn-space-3); }
    .filters__item { display: inline-flex; align-items: center; gap: var(--sn-space-2); min-height: 44px; }
    .filters__item input { width: 1.25rem; height: 1.25rem; }
    .found { display: flex; flex-wrap: wrap; align-items: center; gap: var(--sn-space-2) var(--sn-space-4); margin: var(--sn-space-3) 0; color: var(--sn-text-muted); }
    .found p, .tl__item p { margin: 0; }
    .sn-btn { min-height: 44px; }
    .sn-btn--text { margin-inline: calc(-1 * var(--sn-space-2)); }
    .tl { list-style: none; margin: 0; padding: 0; }
    .tl__day { margin: 0; padding: var(--sn-space-2) var(--sn-space-3); font-size: var(--sn-fs-md); background: var(--sn-surface-2); border-radius: var(--sn-radius-sm); }
    .tl__item { display: flex; flex-wrap: wrap; align-items: center; gap: 0 var(--sn-space-4); padding: var(--sn-space-2) var(--sn-space-3); border-bottom: 1px solid var(--sn-border); }
    .tl__item:last-child { border-bottom: 0; }
    .tl__text { flex: 1 1 14rem; min-width: 0; overflow-wrap: anywhere; }
    .tl__title { font-weight: 600; }
    .tl__type { font-weight: 600; color: var(--sn-gold-dark); }
  `,
})
export class TimelineSectionComponent implements OnInit {
  private readonly api = inject(ClinicalRecordApi);
  private readonly odontogram = inject(ODONTOGRAM_ENABLED);

  private readonly destroyRef = inject(DestroyRef);
  readonly patientId = input.required<string>();
  readonly navigate = output<RecordTarget>();

  protected readonly formatTime = formatTime;
  protected readonly types = TYPES;
  protected readonly labels = TIMELINE_TYPE_LABELS;
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly page = signal<PageResponse<TimelineItem> | null>(null);
  protected readonly selected = signal<TimelineType[]>([]);
  private current = 0;
  private request?: Subscription;

  /** Consecutive entries of the same day; the order is the one the server returned. */
  protected readonly days = computed(() => {
    const days: { date: string; items: (TimelineItem & { target: ReturnType<typeof destination> })[] }[] = [];
    for (const it of this.page()?.items ?? []) {
      const date = formatDay(it.at);
      if (days.at(-1)?.date !== date) {
        days.push({ date, items: [] });
      }
      days.at(-1)!.items.push({ ...it, target: destination(it, this.odontogram) });
    }
    return days;
  });
  /** Names the active filters, so a partial list is never mistaken for the whole one. */
  protected readonly count = computed(() => {
    const total = this.page()?.totalElements ?? 0;
    const text = `${total} ${total === 1 ? 'registro' : 'registros'}`;
    const types = this.selected();
    return types.length > 0 ? `${text} de: ${types.map((t) => TIMELINE_TYPE_LABELS[t]).join(', ')}` : total > 0 ? `${text}, del más reciente al más antiguo` : '';
  });

  ngOnInit(): void {
    this.load();
  }

  protected toggle(type: TimelineType): void {
    this.selected.update((list) => (list.includes(type) ? list.filter((t) => t !== type) : [...list, type]));
    this.current = 0;
    this.load();
  }

  protected clear(): void {
    this.selected.set([]);
    this.current = 0;
    this.load();
  }

  protected go(page: number): void {
    this.current = page;
    this.load();
  }

  protected load(): void {
    this.status.set('loading');
    this.request?.unsubscribe(); // only the latest query counts
    this.request = this.api.timeline(this.patientId(), this.selected(), this.current, PAGE_SIZE).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (p) => {
        this.page.set(p);
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(clinicalError(e, 'No se pudo cargar la línea de tiempo.'));
        this.status.set('error');
      },
    });
  }
}
