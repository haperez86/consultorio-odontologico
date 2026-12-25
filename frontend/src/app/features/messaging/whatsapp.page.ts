import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { NoticeComponent } from '../../shared/ui/notice.component';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { errorMessage } from '../../shared/util/http-errors';
import { ConnectionPanelComponent } from './connection-panel.component';
import { EffectiveConfigPanelComponent } from './effective-config-panel.component';
import { HistoryPanelComponent } from './history-panel.component';
import { MessagingApi } from './messaging-api.service';
import { Connection } from './messaging.models';
import { SettingsPanelComponent } from './settings-panel.component';
import { TemplatesPanelComponent } from './templates-panel.component';

/** WhatsApp configuration (`messaging:read`). Phase 1 runs on a simulated provider: nothing is sent to patients. */
@Component({
  selector: 'app-whatsapp-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [NoticeComponent, StateMessageComponent, ConnectionPanelComponent, EffectiveConfigPanelComponent, SettingsPanelComponent, TemplatesPanelComponent, HistoryPanelComponent],
  template: `
    <header class="sn-page-head">
      <div class="sn-page-head__title">
        <h1>WhatsApp</h1>
        <p class="sn-page-head__sub">Conexión, notificaciones, plantillas e historial de mensajes del consultorio.</p>
      </div>
    </header>

    @switch (status()) {
      @case ('loading') { <sn-state kind="loading" message="Cargando configuración…" /> }
      @case ('error') { <sn-state kind="error" [message]="loadError()" (retry)="load()" /> }
      @default {
        @if (connection(); as c) {
          @if (c.simulation) {
            <sn-notice tone="info" role="status"><strong>SIMULACIÓN:</strong> no se envía ningún mensaje real a pacientes.</sn-notice>
          }
          <div class="stack">
            <app-connection-panel [connection]="c" (saved)="connection.set($event)" />
            <app-effective-config-panel [connection]="c" />
            <app-settings-panel />
            <app-templates-panel />
            <app-history-panel />
          </div>
        }
      }
    }
  `,
  styles: `
    :host { display: block; }
    .stack { display: grid; grid-template-columns: minmax(0, 1fr); gap: var(--sn-space-4); }
  `,
})
export class WhatsappPage implements OnInit {
  private readonly api = inject(MessagingApi);
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly connection = signal<Connection | null>(null);

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.status.set('loading');
    this.api.connection().subscribe({
      next: (c) => {
        this.connection.set(c);
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudo cargar la configuración de WhatsApp.'));
        this.status.set('error');
      },
    });
  }
}
