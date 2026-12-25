import { DatePipe, NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { Observable } from 'rxjs';
import { SessionService } from '../../core/auth/session.service';
import { SheetComponent } from '../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';
import { errorMessage } from '../../shared/util/http-errors';
import { MessagingApi } from './messaging-api.service';
import {
  MESSAGE_STATUSES,
  MessageHistoryEntry,
  MessageStatus,
  OutboundMessage,
  ProcessResult,
  kindLabel,
  reasonLabel,
  statusFilterLabel,
  statusLabel,
  statusTone,
} from './messaging.models';

/** Message log with queue actions. Simulated messages always read "(simulado)"; nothing simulated is "delivered". */
@Component({
  selector: 'app-history-panel',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [DatePipe, NgTemplateOutlet, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent],
  template: `
    <section class="panel" aria-labelledby="wa-hist-h">
      <h2 id="wa-hist-h">Historial de mensajes</h2>
      <div class="sn-toolbar">
        <div class="sn-field">
          <label for="wa-filter">Estado</label>
          <select id="wa-filter" (change)="setFilter($any($event.target).value)">
            <option value="">Todos</option>
            @for (s of statuses; track s) { <option [value]="s">{{ filterLabel(s) }}</option> }
          </select>
        </div>
        <button type="button" class="sn-btn sn-btn--ghost" (click)="load()">Actualizar</button>
        @if (canSend()) {
          <button type="button" class="sn-btn sn-btn--gold" [disabled]="busy()" (click)="process()">Procesar cola ahora</button>
        }
      </div>
      @if (processResult(); as r) {
        <div class="sn-alert sn-alert--ok" role="status">
          Cola procesada: {{ r.processed }} procesados, {{ r.sent }} enviados, {{ r.failed }} fallidos, {{ r.blocked }} bloqueados, {{ r.retried }} reintentados.
        </div>
      }
      @if (actionError(); as text) {
        <div class="sn-alert" role="alert">{{ text }}</div>
      }
      @switch (status()) {
        @case ('loading') { <sn-state kind="loading" message="Cargando mensajes…" /> }
        @case ('error') { <sn-state kind="error" [message]="loadError()" (retry)="load()" /> }
        @default {
          @if (messages().length === 0) {
            <sn-state kind="empty" message="No hay mensajes registrados con este filtro." [reason]="filter() ? 'Elige «Todos» para ver el historial completo.' : null"></sn-state>
          } @else {
            <ul class="cards">
              @for (m of messages(); track m.id) {
                <li class="sn-item-card">
                  <h3>{{ m.patientName || 'Paciente sin nombre' }}</h3>
                  <p>{{ kind(m) }} · {{ m.createdAt | date: 'dd/MM/yyyy HH:mm' }}</p>
                  <p><sn-status-badge [tone]="tone(m)" [label]="label(m)" /></p>
                  <p class="muted">Destinatario: {{ m.toPhoneMasked || 'Sin definir' }} · Intentos {{ m.attempts }}/{{ m.maxAttempts }}</p>
                  @if (reason(m); as why) { <p class="why">{{ why }}</p> }
                  <div class="sn-item-card__actions">
                    <ng-container *ngTemplateOutlet="actions; context: { $implicit: m }" />
                  </div>
                </li>
              }
            </ul>
            <div class="wide">
              <table class="sn-table sn-table--compact">
                <caption class="sr-only">Mensajes de WhatsApp</caption>
                <thead>
                  <tr>
                    <th scope="col">Fecha</th><th scope="col">Paciente</th><th scope="col">Tipo</th><th scope="col">Estado</th>
                    <th scope="col">Destinatario</th><th scope="col">Intentos</th><th scope="col">Motivo</th><th scope="col"><span class="sr-only">Acciones</span></th>
                  </tr>
                </thead>
                <tbody>
                  @for (m of messages(); track m.id) {
                    <tr>
                      <td class="nowrap">{{ m.createdAt | date: 'dd/MM/yyyy HH:mm' }}</td>
                      <th scope="row">{{ m.patientName || 'Paciente sin nombre' }}</th>
                      <td>{{ kind(m) }}</td>
                      <td><sn-status-badge [tone]="tone(m)" [label]="label(m)" /></td>
                      <td class="nowrap">{{ m.toPhoneMasked || 'Sin definir' }}</td>
                      <td class="nowrap">{{ m.attempts }}/{{ m.maxAttempts }}</td>
                      <td>{{ reason(m) }}</td>
                      <td class="col-actions"><div class="sn-table__actions"><ng-container *ngTemplateOutlet="actions; context: { $implicit: m }" /></div></td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
          }
        }
      }
    </section>

    <ng-template #actions let-m>
      <button type="button" class="sn-btn sn-btn--ghost" (click)="openHistory(m)" [attr.aria-label]="'Ver historial del mensaje de ' + name(m)">Ver historial</button>
      @if (canSend()) {
        @if (m.status === 'FAILED' && m.errorCode === 'OUTCOME_UNKNOWN') {
          @if (confirmingId() !== m.id) {
            <button type="button" class="sn-btn sn-btn--ghost" [disabled]="busy()" (click)="confirmingId.set(m.id)" [attr.aria-label]="'Revisar el resultado incierto del mensaje de ' + name(m)">Revisar y reintentar</button>
          } @else {
            <p class="meta" role="alert">Meta pudo haber recibido este mensaje. Si lo reenvía, el paciente puede recibir un duplicado. Verifique en WhatsApp Manager antes de continuar.</p>
            <button type="button" class="sn-btn sn-btn--ghost" [disabled]="busy()" (click)="retry(m)" [attr.aria-label]="'Aceptar el riesgo de duplicado y reenviar el mensaje de ' + name(m)">Acepto el riesgo: reenviar</button>
            <button type="button" class="sn-btn sn-btn--ghost" (click)="confirmingId.set(null)">Dejarlo como está</button>
          }
        } @else if (m.status === 'FAILED' || m.status === 'DEAD') {
          <button type="button" class="sn-btn sn-btn--ghost" [disabled]="busy()" (click)="retry(m)" [attr.aria-label]="'Reintentar el mensaje de ' + name(m)">Reintentar</button>
        }
        @if (m.status === 'PENDING') {
          <button type="button" class="sn-btn sn-btn--ghost" [disabled]="busy()" (click)="cancel(m)" [attr.aria-label]="'Cancelar el mensaje de ' + name(m)">Cancelar</button>
        }
      }
    </ng-template>

    @if (target(); as m) {
      <sn-sheet [heading]="'Historial del mensaje de ' + name(m)" (closed)="target.set(null)">
        @if (m.simulated) {
          <p class="sn-hint">Mensaje simulado: nunca se envió a un paciente real.</p>
        }
        @if (historyStatus() === 'loading') {
          <sn-state kind="loading" message="Cargando historial…" />
        } @else if (historyStatus() === 'error') {
          <sn-state kind="error" [message]="historyError()" (retry)="openHistory(m)" />
        } @else if (history().length === 0) {
          <sn-state kind="empty" message="Sin cambios de estado registrados." />
        } @else {
          <ol class="timeline">
            @for (h of history(); track $index) {
              <li>
                <sn-status-badge [tone]="tone(h)" [label]="label({ status: h.status, simulated: m.simulated })" />
                <span class="muted">{{ h.at | date: 'dd/MM/yyyy HH:mm:ss' }}</span>
                @if (h.detail) { <span class="detail">{{ reasonText(h.detail) }}</span> }
              </li>
            }
          </ol>
        }
        <sn-sticky-actions>
          <button type="button" class="sn-btn sn-btn--gold" (click)="target.set(null)">Cerrar</button>
        </sn-sticky-actions>
      </sn-sheet>
    }
  `,
  styles: `
    :host { display: block; }
    .panel { padding: var(--sn-space-4); background: var(--sn-white); border: 1px solid var(--sn-border); border-radius: var(--sn-radius-lg); box-shadow: var(--sn-shadow-sm); }
    h2 { margin: 0 0 var(--sn-space-3); font-size: var(--sn-fs-lg); }
    .cards { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--sn-space-3); }
    .wide { display: none; }
    .muted { color: var(--sn-text-muted); }
    .why { color: var(--sn-danger); overflow-wrap: anywhere; }
    .sr-only { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); white-space: nowrap; }
    .timeline { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--sn-space-3); }
    .timeline li { display: flex; flex-wrap: wrap; gap: var(--sn-space-2); align-items: center; }
    .detail { flex-basis: 100%; overflow-wrap: anywhere; }
    @media (min-width: 1520px) {
      .cards { display: none; }
      .wide { display: block; overflow-x: auto; border: 1px solid var(--sn-border); border-radius: var(--sn-radius-lg); }
    }
  `,
})
export class HistoryPanelComponent implements OnInit {
  private readonly api = inject(MessagingApi);
  private readonly session = inject(SessionService);

  protected readonly statuses = MESSAGE_STATUSES;
  protected readonly filterLabel = statusFilterLabel;
  protected readonly canSend = computed(() => (this.session.user(), this.session.hasPermission('messaging:send')));

  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly messages = signal<OutboundMessage[]>([]);
  protected readonly filter = signal<MessageStatus | null>(null);
  protected readonly busy = signal(false);
  /** The message whose uncertain outcome the person is reviewing before confirming a retry. */
  protected readonly confirmingId = signal<string | null>(null);
  protected readonly processResult = signal<ProcessResult | null>(null);
  protected readonly actionError = signal<string | null>(null);

  protected readonly target = signal<OutboundMessage | null>(null);
  protected readonly history = signal<MessageHistoryEntry[]>([]);
  protected readonly historyStatus = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly historyError = signal('');

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.status.set('loading');
    this.api.messages(this.filter()).subscribe({
      next: (list) => {
        this.messages.set(list);
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudieron cargar los mensajes.'));
        this.status.set('error');
      },
    });
  }

  protected setFilter(value: string): void {
    this.filter.set(value ? (value as MessageStatus) : null);
    this.load();
  }

  protected kind(m: OutboundMessage): string {
    return kindLabel(m.kind);
  }

  protected label(m: { status: MessageStatus; simulated: boolean }): string {
    return statusLabel(m.status, m.simulated);
  }

  protected tone(m: { status: MessageStatus }) {
    return statusTone(m.status);
  }

  protected name(m: OutboundMessage): string {
    return m.patientName || 'paciente sin nombre';
  }

  protected reason(m: OutboundMessage): string | null {
    return reasonLabel(m.blockedReason ?? m.errorCode);
  }

  protected reasonText(detail: string): string {
    return reasonLabel(detail) ?? detail;
  }

  protected openHistory(m: OutboundMessage): void {
    this.target.set(m);
    this.historyStatus.set('loading');
    this.api.history(m.id).subscribe({
      next: (h) => {
        this.history.set(h);
        this.historyStatus.set('ready');
      },
      error: (e) => {
        this.historyError.set(errorMessage(e, 'No se pudo cargar el historial.'));
        this.historyStatus.set('error');
      },
    });
  }

  protected process(): void {
    this.run(this.api.process(), (r) => this.processResult.set(r), 'No se pudo procesar la cola.');
  }

  protected retry(m: OutboundMessage): void {
    const uncertain = m.status === 'FAILED' && m.errorCode === 'OUTCOME_UNKNOWN';
    this.run(this.api.retry(m.id, uncertain), () => this.afterAction(), 'No se pudo reintentar el mensaje.');
  }

  protected cancel(m: OutboundMessage): void {
    this.run(this.api.cancel(m.id), () => this.afterAction(), 'No se pudo cancelar el mensaje.');
  }

  private afterAction(): void {
    this.confirmingId.set(null);
    this.processResult.set(null);
  }

  private run<T>(call: Observable<T>, ok: (r: T) => void, fallback: string): void {
    this.busy.set(true);
    this.actionError.set(null);
    call.subscribe({
      next: (r) => {
        this.busy.set(false);
        ok(r);
        this.load();
      },
      error: (e) => {
        this.busy.set(false);
        this.actionError.set(errorMessage(e, fallback));
      },
    });
  }
}
