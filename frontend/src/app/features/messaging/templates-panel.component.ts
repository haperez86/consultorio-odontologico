import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../shared/ui/status-badge.component';
import { errorMessage } from '../../shared/util/http-errors';
import { MessagingApi } from './messaging-api.service';
import { APPROVAL_LABELS, MessageTemplate, kindLabel } from './messaging.models';

/** Read-only template catalog. Approval happens with the provider in a later phase. */
@Component({
  selector: 'app-templates-panel',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [StateMessageComponent, StatusBadgeComponent],
  template: `
    <section class="panel" aria-labelledby="wa-tpl-h">
      <h2 id="wa-tpl-h">Plantillas</h2>
      @switch (status()) {
        @case ('loading') { <sn-state kind="loading" message="Cargando plantillas…" /> }
        @case ('error') { <sn-state kind="error" [message]="loadError()" (retry)="load()" /> }
        @default {
          @if (templates().length === 0) {
            <sn-state kind="empty" message="Aún no hay plantillas disponibles." />
          } @else {
            <ul class="list">
              @for (t of templates(); track t.id) {
                <li class="sn-item-card">
                  <h3>{{ t.code }}</h3>
                  <p class="meta">{{ kindLabel(t.kind) }} · Idioma {{ t.language }} · Categoría {{ t.category }}@if (t.qualityScore) { · Calidad {{ t.qualityScore }} }</p>
                  <p><sn-status-badge [tone]="approval(t).tone" [label]="approval(t).label" /></p>
                  <p class="body">{{ t.bodyPreview }}</p>
                  <p class="meta">
                    Variables:
                    @if (t.variables.length > 0) { {{ t.variables.join(', ') }} } @else { ninguna }
                  </p>
                </li>
              }
            </ul>
          }
        }
      }
    </section>
  `,
  styles: `
    :host { display: block; }
    .panel { padding: var(--sn-space-4); background: var(--sn-white); border: 1px solid var(--sn-border); border-radius: var(--sn-radius-lg); box-shadow: var(--sn-shadow-sm); }
    h2 { margin: 0 0 var(--sn-space-3); font-size: var(--sn-fs-lg); }
    .list { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--sn-space-3); }
    .meta { color: var(--sn-text-muted); font-size: var(--sn-fs-sm); overflow-wrap: anywhere; }
    .body { padding: var(--sn-space-2) var(--sn-space-3); background: var(--sn-surface-2); border-radius: var(--sn-radius); overflow-wrap: anywhere; }
    @media (min-width: 1200px) { .list { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
  `,
})
export class TemplatesPanelComponent implements OnInit {
  private readonly api = inject(MessagingApi);
  protected readonly kindLabel = kindLabel;
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly templates = signal<MessageTemplate[]>([]);

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.status.set('loading');
    this.api.templates().subscribe({
      next: (list) => {
        this.templates.set(list);
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudieron cargar las plantillas.'));
        this.status.set('error');
      },
    });
  }

  protected approval(t: MessageTemplate) {
    return APPROVAL_LABELS[t.approvalStatus];
  }
}
