import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subscription } from 'rxjs';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { formatDateTime } from '../../../shared/util/format';
import { ClinicalRecordApi } from '../clinical-record.api';
import { ClinicalSummary, EncounterSummary } from '../clinical-record.models';
import type { RecordTarget } from './clinical-record.page';

const SHOWN = 3;

/** Latest encounters of the record (R5.3): the open one first, each one opens directly. */
@Component({
  selector: 'sn-last-encounters',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [StateMessageComponent, StatusBadgeComponent],
  template: `
    <section class="sn-card sn-card--flat sn-section" aria-labelledby="last-encounters-title">
      <h2 id="last-encounters-title">Últimas atenciones</h2>
      @if (visits().length > 0) {
        <ul data-testid="last-encounters">
          @for (e of visits(); track e.id) {
            <li class="visit">
              <div class="visit__text">
                <h3>{{ formatDateTime(e.startedAt) }}</h3>
                <p class="visit__reason">{{ e.reason }}</p>
                <p class="sn-hint">{{ e.professional.displayName }}</p>
              </div>
              @if (e.status === 'OPEN') { <sn-status-badge label="En curso" tone="warn" /> }
              @else { <sn-status-badge label="Cerrada" tone="ok" /> }
              <button type="button" class="sn-btn" [class.sn-btn--gold]="continues(e)" [class.sn-btn--ghost]="!continues(e)"
                [attr.aria-describedby]="'visit-' + e.id" (click)="navigate.emit({ section: 'atenciones', encounterId: e.id })">{{ continues(e) ? 'Continuar atención' : 'Ver atención' }}</button>
              <span hidden [id]="'visit-' + e.id">{{ formatDateTime(e.startedAt) }}</span>
            </li>
          }
        </ul>
      }
      @switch (status()) {
        @case ('loading') { <sn-state kind="loading" message="Cargando atenciones…" /> }
        @case ('error') { <sn-state kind="error" [message]="'No se pudieron cargar las últimas atenciones.'" (retry)="load()" /> }
        @default {
          @if (visits().length === 0) {
            <sn-state kind="empty" message="Aún no hay atenciones registradas" />
          }
        }
      }
      @if (summary().counts.encounters > 1) {
        <button type="button" class="sn-btn sn-btn--text" (click)="navigate.emit({ section: 'atenciones' })">Ver las {{ summary().counts.encounters }} atenciones</button>
      }
    </section>
  `,
  styles: `
    ul { margin: 0; padding: 0; list-style: none; }
    .visit { display: flex; flex-wrap: wrap; align-items: center; gap: var(--sn-space-2) var(--sn-space-4); padding: var(--sn-space-3) 0; border-top: 1px solid var(--sn-border); }
    .visit:first-child { border-top: 0; }
    .visit__text { flex: 1 1 14rem; min-width: 0; overflow-wrap: anywhere; }
    h3, p { margin: 0; }
    h3 { font-size: var(--sn-fs-base); }
    .visit__reason { white-space: pre-wrap; }
    .sn-btn { min-height: 44px; }
    .sn-btn--text { margin-inline: calc(-1 * var(--sn-space-2)); }
  `,
})
export class LastEncountersComponent implements OnInit {
  private readonly api = inject(ClinicalRecordApi);
  private readonly destroyRef = inject(DestroyRef);

  readonly summary = input.required<ClinicalSummary>();
  readonly patientId = input.required<string>();
  readonly canWrite = input(false);
  readonly navigate = output<RecordTarget>();

  protected readonly formatDateTime = formatDateTime;
  protected readonly status = signal<'loading' | 'ready' | 'error'>('ready');
  private readonly loaded = signal<EncounterSummary[]>([]);
  private request?: Subscription;
  /** The open encounter comes with the summary, so it stays available even if the list fails. */
  protected readonly visits = computed(() => {
    const open = this.summary().openEncounter;
    return (open ? [open, ...this.loaded().filter((e) => e.id !== open.id)] : this.loaded()).slice(0, SHOWN);
  });

  ngOnInit(): void {
    if (this.summary().counts.encounters > 0) {
      this.load();
    }
  }

  protected continues(e: EncounterSummary): boolean {
    return e.status === 'OPEN' && this.canWrite();
  }

  protected load(): void {
    this.request?.unsubscribe();
    this.status.set('loading');
    this.request = this.api.encounters(this.patientId(), 0, SHOWN).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (p) => {
        this.loaded.set(p.items);
        this.status.set('ready');
      },
      error: () => this.status.set('error'),
    });
  }
}
