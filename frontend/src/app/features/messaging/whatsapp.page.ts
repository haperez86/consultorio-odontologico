import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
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
  imports: [StateMessageComponent, ConnectionPanelComponent, EffectiveConfigPanelComponent, SettingsPanelComponent, TemplatesPanelComponent, HistoryPanelComponent],
  template: `
    <header class="sn-page-head">
      <h1>WhatsApp</h1>
      <p class="sn-muted">Conexión, notificaciones, plantillas e historial de mensajes del consultorio.</p>
    </header>

    @switch (status()) {
      @case ('loading') { <sn-state kind="loading" message="Cargando configuración…" /> }
      @case ('error') { <sn-state kind="error" [message]="loadError()" (retry)="load()" /> }
      @default {
        @if (connection(); as c) {
          @if (c.simulation) {
            <div class="sn-alert sim" role="status"><strong>SIMULACIÓN:</strong> no se envía ningún mensaje real a pacientes.</div>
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
    .sim { border-left: 4px solid var(--sn-gold); font-size: var(--sn-fs-base); }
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
