import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { SessionService } from '../../core/auth/session.service';
import { SheetComponent } from '../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';
import { errorMessage } from '../../shared/util/http-errors';
import { MessagingApi } from './messaging-api.service';
import { MessagingSettings, NO_RESPONSE_LABELS, NoResponseAction, OUTCOME_LABELS, SettingsUpdate, SimulationOutcome } from './messaging.models';

/** Notification preferences. Nothing is imposed: every default is off or undefined until the clinic decides. */
@Component({
  selector: 'app-settings-panel',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent],
  template: `
    <section class="panel" aria-labelledby="wa-set-h">
      <header class="panel__head">
        <h2 id="wa-set-h">Notificaciones</h2>
        @if (canConfig() && settings()) {
          <button type="button" class="sn-btn sn-btn--ghost" (click)="openEdit()">Editar notificaciones</button>
        }
      </header>
      @if (notice(); as text) {
        <div class="sn-alert sn-alert--ok" role="status">{{ text }}</div>
      }
      @switch (status()) {
        @case ('loading') { <sn-state kind="loading" message="Cargando preferencias…" /> }
        @case ('error') { <sn-state kind="error" [message]="loadError()" (retry)="load()" /> }
        @default {
          @if (settings(); as s) {
            <p class="master">
              Notificaciones:
              <sn-status-badge [tone]="s.notificationsEnabled ? 'ok' : 'muted'" [label]="s.notificationsEnabled ? 'Activas' : 'Desactivadas'" />
            </p>
            <ul class="toggles" aria-label="Tipos de notificación">
              <li>Confirmación de cita nueva <sn-status-badge [tone]="s.notifyOnCreate ? 'ok' : 'muted'" [label]="onOff(s.notifyOnCreate)" /></li>
              <li>Cancelación de cita <sn-status-badge [tone]="s.notifyOnCancel ? 'ok' : 'muted'" [label]="onOff(s.notifyOnCancel)" /></li>
              <li>Reprogramación de cita <sn-status-badge [tone]="s.notifyOnReschedule ? 'ok' : 'muted'" [label]="onOff(s.notifyOnReschedule)" /></li>
              <li>Recordatorios de cita <sn-status-badge [tone]="s.remindersEnabled ? 'ok' : 'muted'" [label]="onOff(s.remindersEnabled)" /></li>
            </ul>
            <dl class="facts">
              <div>
                <dt>Anticipación del recordatorio</dt>
                <dd>
                  @if (s.reminderLeadMinutes !== null) { {{ s.reminderLeadMinutes }} minutos antes }
                  @else { <em class="none">Sin definir (lo decide el consultorio)</em> }
                </dd>
              </div>
              <div>
                <dt>Recordatorio adicional</dt>
                <dd>
                  @if (s.reminderFollowupLeadMinutes !== null) { {{ s.reminderFollowupLeadMinutes }} minutos antes }
                  @else { <em class="none">No hay</em> }
                </dd>
              </div>
              <div>
                <dt>Plazo para responder</dt>
                <dd>
                  @if (s.confirmationWindowMinutes !== null) { {{ s.confirmationWindowMinutes }} minutos (como máximo hasta la cita) }
                  @else { <em class="none">Hasta la hora de la cita</em> }
                </dd>
              </div>
              <div><dt>Si el paciente no responde</dt><dd>{{ noResponseLabel(s.noResponseAction) }}</dd></div>
              <div>
                <dt>Ventana de envío</dt>
                <dd>
                  @if (s.sendWindowStart && s.sendWindowEnd) { De {{ s.sendWindowStart }} a {{ s.sendWindowEnd }} }
                  @else { <em class="none">Sin definir</em> }
                </dd>
              </div>
              <div><dt>Resultado de la simulación</dt><dd>{{ outcomeLabel(s.simulationOutcome) }}</dd></div>
              <div><dt>Intentos máximos por mensaje</dt><dd>{{ s.maxAttempts }}</dd></div>
            </dl>
          }
        }
      }
    </section>

    @if (editOpen()) {
      <sn-sheet heading="Editar notificaciones" (closed)="editOpen.set(false)">
        @if (formError(); as text) {
          <div class="sn-alert" role="alert">{{ text }}</div>
        }
        <form [formGroup]="form" (ngSubmit)="save()" novalidate>
          <label class="check"><input type="checkbox" formControlName="notificationsEnabled" /><span>Activar notificaciones</span></label>
          <label class="check"><input type="checkbox" formControlName="notifyOnCreate" /><span>Confirmación de cita nueva</span></label>
          <label class="check"><input type="checkbox" formControlName="notifyOnCancel" /><span>Cancelación de cita</span></label>
          <label class="check"><input type="checkbox" formControlName="notifyOnReschedule" /><span>Reprogramación de cita</span></label>
          <label class="check"><input type="checkbox" formControlName="remindersEnabled" /><span>Recordatorios de cita</span></label>
          <div class="sn-field">
            <label for="wa-lead">Anticipación del recordatorio (minutos)</label>
            <input id="wa-lead" type="number" min="1" step="1" inputmode="numeric" formControlName="reminderLeadMinutes" />
            <p class="sn-field__help">Déjalo vacío si el consultorio aún no lo define.</p>
          </div>
          <div class="sn-field">
            <label for="wa-followup">Recordatorio adicional (minutos antes de la cita)</label>
            <input id="wa-followup" type="number" min="1" step="1" inputmode="numeric" formControlName="reminderFollowupLeadMinutes" />
            <p class="sn-field__help">Vacío = no hay recordatorio adicional. Debe ser menor que la anticipación del primero.</p>
          </div>
          <div class="sn-field">
            <label for="wa-window">Plazo para responder (minutos)</label>
            <input id="wa-window" type="number" min="1" step="1" inputmode="numeric" formControlName="confirmationWindowMinutes" />
            <p class="sn-field__help">Vacío = el paciente puede responder hasta la hora de la cita.</p>
          </div>
          <div class="sn-field">
            <label for="wa-noresp">Si el paciente no responde</label>
            <select id="wa-noresp" formControlName="noResponseAction">
              @for (o of noResponseActions; track o) { <option [value]="o">{{ noResponseLabel(o) }}</option> }
            </select>
            <p class="sn-field__help">La cita no se modifica y la falta de respuesta nunca la confirma.</p>
          </div>
          <div class="sn-field">
            <label for="wa-win-start">Inicio de la ventana de envío</label>
            <input id="wa-win-start" type="time" formControlName="sendWindowStart" />
          </div>
          <div class="sn-field">
            <label for="wa-win-end">Fin de la ventana de envío</label>
            <input id="wa-win-end" type="time" formControlName="sendWindowEnd" />
          </div>
          <div class="sn-field">
            <label for="wa-outcome">Resultado de la simulación</label>
            <select id="wa-outcome" formControlName="simulationOutcome">
              @for (o of outcomes; track o) { <option [value]="o">{{ outcomeLabel(o) }}</option> }
            </select>
            <p class="sn-field__help">Solo afecta al proveedor simulado.</p>
          </div>
          @if (validationError(); as text) {
            <p class="sn-error" role="alert">{{ text }}</p>
          }
          <sn-sticky-actions>
            <button type="button" class="sn-btn sn-btn--ghost" (click)="editOpen.set(false)">Cancelar</button>
            <button type="submit" class="sn-btn sn-btn--gold" [disabled]="busy()">Guardar notificaciones</button>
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
    .master { margin: 0 0 var(--sn-space-3); font-weight: 600; }
    .toggles { list-style: none; margin: 0 0 var(--sn-space-3); padding: 0; display: grid; gap: var(--sn-space-2); }
    .toggles li { display: flex; flex-wrap: wrap; gap: var(--sn-space-2); align-items: center; justify-content: space-between; padding-block: var(--sn-space-1); border-bottom: 1px solid var(--sn-border); }
    .facts { display: grid; gap: var(--sn-space-3); margin: 0; }
    dt { font-size: var(--sn-fs-sm); color: var(--sn-text-muted); }
    dd { margin: 0; font-weight: 600; }
    .none { font-weight: 400; color: var(--sn-text-muted); }
    .check { display: flex; align-items: center; justify-content: flex-start; gap: var(--sn-space-2); min-height: 2.75rem; }
    .check input { width: 1.375rem; height: 1.375rem; flex: none; margin: 0; }
    @media (min-width: 768px) { .facts { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
  `,
})
export class SettingsPanelComponent implements OnInit {
  private readonly api = inject(MessagingApi);
  private readonly session = inject(SessionService);
  private readonly fb = inject(FormBuilder);

  protected readonly outcomes: SimulationOutcome[] = ['DELIVER', 'FAIL_TRANSIENT', 'FAIL_PERMANENT'];
  protected readonly noResponseActions: NoResponseAction[] = ['MARK_EXPIRED', 'KEEP_PENDING'];
  protected readonly canConfig = computed(() => (this.session.user(), this.session.hasPermission('messaging:config')));
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly settings = signal<MessagingSettings | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly editOpen = signal(false);
  protected readonly busy = signal(false);
  protected readonly formError = signal<string | null>(null);
  protected readonly validationError = signal<string | null>(null);

  protected readonly form = this.fb.group({
    notificationsEnabled: [false],
    notifyOnCreate: [false],
    notifyOnCancel: [false],
    notifyOnReschedule: [false],
    remindersEnabled: [false],
    reminderLeadMinutes: [null as number | string | null],
    sendWindowStart: [''],
    sendWindowEnd: [''],
    simulationOutcome: ['DELIVER' as SimulationOutcome],
    reminderFollowupLeadMinutes: [null as number | string | null],
    confirmationWindowMinutes: [null as number | string | null],
    noResponseAction: ['MARK_EXPIRED' as NoResponseAction],
  });

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.status.set('loading');
    this.api.settings().subscribe({
      next: (s) => {
        this.settings.set(s);
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudieron cargar las preferencias.'));
        this.status.set('error');
      },
    });
  }

  protected onOff(value: boolean): string {
    return value ? 'Activo' : 'Desactivado';
  }

  protected noResponseLabel(a: NoResponseAction): string {
    return NO_RESPONSE_LABELS[a] ?? a;
  }

  protected outcomeLabel(o: SimulationOutcome): string {
    return OUTCOME_LABELS[o] ?? o;
  }

  protected openEdit(): void {
    const s = this.settings();
    if (!s) {
      return;
    }
    this.form.reset({
      notificationsEnabled: s.notificationsEnabled,
      notifyOnCreate: s.notifyOnCreate,
      notifyOnCancel: s.notifyOnCancel,
      notifyOnReschedule: s.notifyOnReschedule,
      remindersEnabled: s.remindersEnabled,
      reminderLeadMinutes: s.reminderLeadMinutes,
      sendWindowStart: s.sendWindowStart ?? '',
      sendWindowEnd: s.sendWindowEnd ?? '',
      simulationOutcome: s.simulationOutcome,
      reminderFollowupLeadMinutes: s.reminderFollowupLeadMinutes,
      confirmationWindowMinutes: s.confirmationWindowMinutes,
      noResponseAction: s.noResponseAction,
    });
    this.formError.set(null);
    this.validationError.set(null);
    this.editOpen.set(true);
  }

  protected save(): void {
    const v = this.form.getRawValue();
    const raw = v.reminderLeadMinutes === null ? '' : String(v.reminderLeadMinutes).trim();
    let lead: number | null = null;
    if (raw !== '') {
      lead = Number(raw);
      if (!Number.isInteger(lead) || lead <= 0) {
        this.validationError.set('La anticipación debe ser un número entero de minutos mayor que cero, o quedar vacía.');
        return;
      }
    }
    const followup = optionalMinutes(v.reminderFollowupLeadMinutes);
    const window = optionalMinutes(v.confirmationWindowMinutes);
    if (followup === 'invalid' || window === 'invalid') {
      this.validationError.set('El recordatorio adicional y el plazo deben ser números enteros de minutos mayores que cero, o quedar vacíos.');
      return;
    }
    if (followup !== null && (lead === null || followup >= lead)) {
      this.validationError.set('El recordatorio adicional debe salir más cerca de la cita que el primero (menos minutos de anticipación).');
      return;
    }
    const start = v.sendWindowStart || null;
    const end = v.sendWindowEnd || null;
    if ((start === null) !== (end === null)) {
      this.validationError.set('Indica el inicio y el fin de la ventana de envío, o deja ambos vacíos.');
      return;
    }
    if (start !== null && end !== null && start >= end) {
      this.validationError.set('El inicio de la ventana debe ser anterior al fin.');
      return;
    }
    this.validationError.set(null);
    const body: SettingsUpdate = {
      notificationsEnabled: !!v.notificationsEnabled,
      notifyOnCreate: !!v.notifyOnCreate,
      notifyOnCancel: !!v.notifyOnCancel,
      notifyOnReschedule: !!v.notifyOnReschedule,
      remindersEnabled: !!v.remindersEnabled,
      reminderLeadMinutes: lead,
      sendWindowStart: start,
      sendWindowEnd: end,
      simulationOutcome: v.simulationOutcome ?? 'DELIVER',
      reminderFollowupLeadMinutes: followup,
      confirmationWindowMinutes: window,
      noResponseAction: v.noResponseAction ?? 'MARK_EXPIRED',
    };
    this.busy.set(true);
    this.api.updateSettings(body).subscribe({
      next: (s) => {
        this.busy.set(false);
        this.settings.set(s);
        this.editOpen.set(false);
        this.notice.set('Preferencias guardadas.');
      },
      error: (e) => {
        this.busy.set(false);
        this.formError.set(errorMessage(e, 'No se pudieron guardar las preferencias.'));
      },
    });
  }
}

/** Minutos opcionales de un campo numérico: vacío → null, entero > 0 → número, otro valor → 'invalid'. */
function optionalMinutes(value: number | string | null): number | null | 'invalid' {
  const raw = value === null ? '' : String(value).trim();
  if (raw === '') {
    return null;
  }
  const n = Number(raw);
  return Number.isInteger(n) && n > 0 ? n : 'invalid';
}
