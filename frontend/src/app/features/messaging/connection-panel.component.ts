import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, input, output, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { SessionService } from '../../core/auth/session.service';
import { SheetComponent } from '../../shared/ui/sheet.component';
import { StatusBadgeComponent } from '../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';
import { errorMessage } from '../../shared/util/http-errors';
import { MessagingApi } from './messaging-api.service';
import { CONNECTION_STATUS, Connection, PROVIDER_LABELS, ProviderCode, READINESS } from './messaging.models';

/** Connection summary; editing needs `messaging:config`. The access token is never requested nor shown. */
@Component({
  selector: 'app-connection-panel',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, DatePipe, SheetComponent, StatusBadgeComponent, StickyActionsComponent],
  template: `
    <section class="panel" aria-labelledby="wa-conn-h">
      <header class="panel__head">
        <h2 id="wa-conn-h">Conexión</h2>
        @if (canConfig()) {
          <div class="panel__actions">
            @if (!connection().simulation) {
              <button type="button" class="sn-btn sn-btn--ghost" [disabled]="busy()" (click)="validate()">Validar conexión</button>
              <button type="button" class="sn-btn sn-btn--ghost" [disabled]="busy()" (click)="sync()">Sincronizar plantillas</button>
            }
            <button type="button" class="sn-btn sn-btn--ghost" (click)="openEdit()">Editar conexión</button>
          </div>
        }
      </header>
      <div class="mode" [class.mode--danger]="readiness().tone === 'danger'">
        <sn-status-badge [tone]="readiness().tone" [label]="readiness().label" />
        <span>{{ readiness().help }}</span>
      </div>
      @if (connection().lastCheckError; as err) {
        <div class="sn-alert" role="alert">La validación con Meta falló ({{ err }}). Revise las credenciales en el servidor.</div>
      }
      @if (savedNotice(); as text) {
        <div class="sn-alert sn-alert--ok" role="status">{{ text }}</div>
      }
      <dl class="facts">
        <div><dt>Proveedor</dt><dd>{{ providerLabel() }}</dd></div>
        <div>
          <dt>Estado de conexión</dt>
          <dd><sn-status-badge [tone]="status().tone" [label]="status().label" /></dd>
        </div>
        <div><dt>Número comercial</dt><dd>@if (connection().displayPhone; as v) { {{ v }} } @else { <em class="none">Sin definir</em> }</dd></div>
        <div><dt>Nombre visible</dt><dd>@if (connection().displayName; as v) { {{ v }} } @else { <em class="none">Sin definir</em> }</dd></div>
        <div><dt>Identificador de cuenta (WABA)</dt><dd>@if (connection().wabaId; as v) { {{ v }} } @else { <em class="none">Sin definir</em> }</dd></div>
        <div><dt>Identificador del número</dt><dd>@if (connection().phoneNumberId; as v) { {{ v }} } @else { <em class="none">Sin definir</em> }</dd></div>
        <div><dt>Token de acceso</dt><dd>{{ connection().tokenConfigured ? 'Configurado' : 'No configurado' }}</dd></div>
        @if (!connection().simulation) {
          <div><dt>Envío real</dt><dd>{{ connection().realSendEnabled ? 'Habilitado en el servidor' : 'Desactivado' }}</dd></div>
          <div><dt>Webhook (secreto de la app / token de verificación)</dt><dd>{{ connection().appSecretConfigured ? 'Secreto sí' : 'Secreto no' }} · {{ connection().verifyTokenConfigured ? 'Verificación sí' : 'Verificación no' }}</dd></div>
          <div><dt>Destinatarios permitidos</dt><dd>{{ connection().allowAnyRecipient ? 'Cualquiera' : connection().allowedRecipients + ' número(s) de prueba' }}</dd></div>
          <div><dt>Versión de Graph API</dt><dd>{{ connection().graphApiVersion }}</dd></div>
        }
        <div><dt>Calidad del número</dt><dd>@if (connection().qualityRating; as v) { {{ v }} } @else { <em class="none">Sin definir</em> }</dd></div>
        @if (connection().lastCheckedAt; as at) {
          <div><dt>Última verificación</dt><dd>{{ at | date: 'dd/MM/yyyy HH:mm' }}</dd></div>
        }
      </dl>
    </section>

    @if (editOpen()) {
      <sn-sheet heading="Editar conexión" (closed)="editOpen.set(false)">
        @if (formError(); as text) {
          <div class="sn-alert" role="alert">{{ text }}</div>
        }
        <form [formGroup]="form" (ngSubmit)="save()" novalidate>
          <div class="sn-field">
            <label for="wa-provider">Proveedor</label>
            <select id="wa-provider" formControlName="provider">
              <option value="SIMULATED">Simulado</option>
              <option value="WHATSAPP_CLOUD">WhatsApp Cloud API</option>
            </select>
          </div>
          <div class="sn-field">
            <label for="wa-phone">Número comercial</label>
            <input id="wa-phone" type="text" formControlName="displayPhone" maxlength="30" autocomplete="off" inputmode="tel" />
          </div>
          <div class="sn-field">
            <label for="wa-name">Nombre visible</label>
            <input id="wa-name" type="text" formControlName="displayName" maxlength="100" autocomplete="off" />
          </div>
          <div class="sn-field">
            <label for="wa-waba">Identificador de cuenta (WABA)</label>
            <input id="wa-waba" type="text" formControlName="wabaId" maxlength="64" autocomplete="off" />
          </div>
          <div class="sn-field">
            <label for="wa-phone-id">Identificador del número</label>
            <input id="wa-phone-id" type="text" formControlName="phoneNumberId" maxlength="64" autocomplete="off" />
          </div>
          <p class="sn-hint">
            El token de acceso se configura en el servidor mediante una variable de entorno; nunca se escribe ni se guarda aquí.
          </p>
          <sn-sticky-actions>
            <button type="button" class="sn-btn sn-btn--ghost" (click)="editOpen.set(false)">Cancelar</button>
            <button type="submit" class="sn-btn sn-btn--gold" [disabled]="busy()">Guardar conexión</button>
          </sn-sticky-actions>
        </form>
      </sn-sheet>
    }
  `,
  styles: `
    :host { display: block; }
    .panel { padding: var(--sn-space-4); background: var(--sn-white); border: 1px solid var(--sn-border); border-radius: var(--sn-radius-lg); box-shadow: var(--sn-shadow-sm); }
    .panel__head { display: flex; flex-wrap: wrap; gap: var(--sn-space-2); align-items: center; justify-content: space-between; margin-bottom: var(--sn-space-3); }
    .panel__head h2 { margin: 0; font-size: var(--sn-fs-lg); }
    .facts { display: grid; gap: var(--sn-space-3); margin: 0; }
    .facts > div { min-width: 0; overflow-wrap: anywhere; }
    dt { font-size: var(--sn-fs-sm); color: var(--sn-text-muted); }
    dd { margin: 0; font-weight: 600; }
    .panel__actions { display: flex; flex-wrap: wrap; gap: var(--sn-space-2); }
    .mode { display: flex; flex-wrap: wrap; gap: var(--sn-space-2); align-items: center; margin-bottom: var(--sn-space-3); }
    .none { font-weight: 400; color: var(--sn-text-muted); }
    @media (min-width: 768px) { .facts { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
    @media (min-width: 1200px) { .facts { grid-template-columns: repeat(4, minmax(0, 1fr)); } }
  `,
})
export class ConnectionPanelComponent {
  private readonly api = inject(MessagingApi);
  private readonly session = inject(SessionService);
  private readonly fb = inject(FormBuilder);

  readonly connection = input.required<Connection>();
  readonly saved = output<Connection>();

  protected readonly canConfig = computed(() => (this.session.user(), this.session.hasPermission('messaging:config')));
  protected readonly status = computed(() => CONNECTION_STATUS[this.connection().status]);
  protected readonly readiness = computed(() => READINESS[this.connection().readiness]);
  protected readonly providerLabel = computed(() => PROVIDER_LABELS[this.connection().provider]);
  protected readonly editOpen = signal(false);
  protected readonly busy = signal(false);
  protected readonly formError = signal<string | null>(null);
  protected readonly savedNotice = signal<string | null>(null);

  protected readonly form = this.fb.nonNullable.group({
    provider: ['SIMULATED' as ProviderCode],
    displayPhone: [''],
    displayName: [''],
    wabaId: [''],
    phoneNumberId: [''],
  });

  protected openEdit(): void {
    const c = this.connection();
    this.form.reset({
      provider: c.provider,
      displayPhone: c.displayPhone ?? '',
      displayName: c.displayName ?? '',
      wabaId: c.wabaId ?? '',
      phoneNumberId: c.phoneNumberId ?? '',
    });
    this.formError.set(null);
    this.editOpen.set(true);
  }

  protected validate(): void {
    this.busy.set(true);
    this.savedNotice.set(null);
    this.api.validateConnection().subscribe({
      next: (c) => {
        this.busy.set(false);
        this.savedNotice.set(c.status === 'CONNECTED' ? 'Conexión validada. Esto no habilita el envío de mensajes.' : null);
        this.saved.emit(c);
      },
      error: (e) => {
        this.busy.set(false);
        this.formError.set(errorMessage(e, 'No se pudo validar la conexión.'));
      },
    });
  }

  protected sync(): void {
    this.busy.set(true);
    this.savedNotice.set(null);
    this.api.syncTemplates().subscribe({
      next: (r) => {
        this.busy.set(false);
        this.savedNotice.set(`Plantillas sincronizadas: ${r.updated} actualizada(s). Recargue la pestaña de plantillas para verlas.`);
      },
      error: (e) => {
        this.busy.set(false);
        this.savedNotice.set(errorMessage(e, 'No se pudo sincronizar las plantillas.'));
      },
    });
  }

  protected save(): void {
    const v = this.form.getRawValue();
    const clean = (s: string): string | null => s.trim() || null;
    this.busy.set(true);
    this.api
      .updateConnection({
        provider: v.provider,
        displayPhone: clean(v.displayPhone),
        displayName: clean(v.displayName),
        wabaId: clean(v.wabaId),
        phoneNumberId: clean(v.phoneNumberId),
      })
      .subscribe({
        next: (c) => {
          this.busy.set(false);
          this.editOpen.set(false);
          this.savedNotice.set('Conexión guardada.');
          this.saved.emit(c);
        },
        error: (e) => {
          this.busy.set(false);
          this.formError.set(errorMessage(e, 'No se pudo guardar la conexión.'));
        },
      });
  }
}
