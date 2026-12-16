import { ChangeDetectionStrategy, Component, OnInit, inject, input, signal } from '@angular/core';
import { PagerComponent } from '../../../shared/ui/pager.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { formatDateTime } from '../../../shared/util/format';
import { ClinicalRecordApi } from '../clinical-record.api';
import { PageResponse, TIMELINE_TYPE_LABELS, TimelineItem, TimelineType } from '../clinical-record.models';
import { clinicalError } from './clinical-errors';

const PAGE_SIZE = 20;
const TYPES = Object.keys(TIMELINE_TYPE_LABELS) as TimelineType[];

/** Chronological view of the record (RF-029/S9), filterable by entry type and paginated. */
@Component({
  selector: 'sn-timeline-section',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [PagerComponent, StateMessageComponent],
  template: `
    <section class="sn-card sn-card--flat sn-section" aria-labelledby="timeline-title">
      <h2 id="timeline-title">Línea de tiempo</h2>
      <fieldset class="sn-fieldset filters">
        <legend>Filtrar por tipo</legend>
        @for (t of types; track t) {
          <label class="filters__item">
            <input type="checkbox" [checked]="selected().includes(t)" (change)="toggle(t)" />
            {{ labels[t] }}
          </label>
        }
        @if (selected().length > 0) {
          <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" (click)="clear()">Quitar filtros</button>
        }
      </fieldset>
      @switch (status()) {
        @case ('loading') { <sn-state kind="loading" message="Cargando línea de tiempo…" /> }
        @case ('error') { <sn-state kind="error" [message]="loadError()" (retry)="load()" /> }
        @default {
          @if (page()?.items?.length) {
            <ol class="tl">
              @for (it of page()!.items; track $index) {
                <li class="tl__item">
                  <p class="tl__type">{{ labels[it.type] }}</p>
                  <p class="tl__title">{{ it.title }}</p>
                  <p class="sn-hint">{{ formatDateTime(it.at) }}@if (it.author) { · {{ it.author.displayName }} }</p>
                </li>
              }
            </ol>
            @if (page()!.totalPages > 1) {
              <sn-pager [page]="page()!.page" [totalPages]="page()!.totalPages" (pageChange)="go($event)" />
            }
          } @else {
            <sn-state kind="empty" message="No hay movimientos para mostrar con estos filtros." />
          }
        }
      }
    </section>
  `,
  styles: `
    .filters { display: flex; flex-wrap: wrap; gap: var(--sn-space-1) var(--sn-space-4); margin-bottom: var(--sn-space-4); }
    .filters__item { display: inline-flex; align-items: center; gap: var(--sn-space-2); min-height: 44px; }
    .filters__item input { width: 1.25rem; height: 1.25rem; }
    .tl { list-style: none; margin: 0; padding: 0 0 0 var(--sn-space-4); border-left: 3px solid var(--sn-gold); display: grid; gap: var(--sn-space-3); }
    .tl__item { padding: var(--sn-space-2) var(--sn-space-3); background: var(--sn-surface); border: 1px solid var(--sn-border); border-radius: var(--sn-radius); overflow-wrap: anywhere; }
    .tl__item p { margin: 0; }
    .tl__type { font-size: var(--sn-fs-sm); font-weight: 700; letter-spacing: 0.04em; text-transform: uppercase; color: var(--sn-gold-dark); }
    .tl__title { font-weight: 600; }
  `,
})
export class TimelineSectionComponent implements OnInit {
  private readonly api = inject(ClinicalRecordApi);

  readonly patientId = input.required<string>();

  protected readonly formatDateTime = formatDateTime;
  protected readonly types = TYPES;
  protected readonly labels = TIMELINE_TYPE_LABELS;
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly page = signal<PageResponse<TimelineItem> | null>(null);
  protected readonly selected = signal<TimelineType[]>([]);
  private current = 0;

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
    this.api.timeline(this.patientId(), this.selected(), this.current, PAGE_SIZE).subscribe({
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
