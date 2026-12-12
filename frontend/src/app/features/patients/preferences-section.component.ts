import { ChangeDetectionStrategy, Component, OnInit, inject, input, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { SheetComponent } from '../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';
import { errorMessage } from '../../shared/util/http-errors';
import { formatDateTime } from '../../shared/util/format';
import {
  COMM_CHANNEL_LABELS,
  CommChannel,
  CommunicationPreference,
  CommunicationPreferenceRequest,
  PREF_STATUS_LABELS,
  PrefStatus,
  RECORD_CHANNEL_LABELS,
  RecordChannel,
} from './patient.models';
import { PatientsApi } from './patients-api.service';

/**
 * Preferencias de comunicación por canal (RF-010, S4). Historial append-only.
 * Registrar una preferencia no envía ningún mensaje: en F1 solo existe la simulación de recordatorios.
 */
@Component({
  selector: 'app-preferences-section',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent],
  template: `
    <section class="sn-card sn-card--flat sn-section" aria-labelledby="prefs-title">
      <div class="sn-page-head">
        <h2 id="prefs-title">Preferencias de comunicación</h2>
        @if (canWrite()) {
          <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" (click)="open()">Registrar preferencia</button>
        }
      </div>
      @switch (status()) {
        @case ('loading') { <sn-state kind="loading" message="Cargando preferencias…" /> }
        @case ('error') { <sn-state kind="error" [message]="loadError()" (retry)="load()" /> }
        @default {
          <dl class="sn-dl">
            @for (ch of channels; track ch[0]) {
              <div>
                <dt>{{ ch[1] }}</dt>
                <dd>
                  @if (current()[ch[0]]; as p) {
                    <sn-status-badge [label]="prefLabels[p.status]" [tone]="p.status === 'OPT_IN' ? 'ok' : 'danger'" />
                    <span class="sn-hint">{{ formatDateTime(p.recordedAt) }}</span>
                  } @else {
                    <sn-status-badge label="Sin registro" tone="muted" />
                  }
                </dd>
              </div>
            }
          </dl>
          @if (history().length > 0) {
            <details>
              <summary>Historial ({{ history().length }} registros)</summary>
              <ul>
                @for (h of history(); track h.id) {
                  <li>
                    {{ channelLabels[h.channel] }}: {{ prefLabels[h.status] }} · {{ sourceLabels[h.source] }} ·
                    {{ formatDateTime(h.recordedAt) }} · {{ h.recordedByName }}
                    @if (h.note) { <br /><span class="sn-hint">{{ h.note }}</span> }
                  </li>
                }
              </ul>
            </details>
          }
        }
      }
    </section>

    @if (formOpen()) {
      <sn-sheet heading="Registrar preferencia" (closed)="formOpen.set(false)">
        @if (formError(); as text) { <div class="sn-alert" role="alert">{{ text }}</div> }
        <form [formGroup]="form" (ngSubmit)="save()" novalidate>
          <div class="sn-form-grid">
            <div class="sn-field">
              <label for="pf-channel">Canal</label>
              <select id="pf-channel" formControlName="channel">
                @for (c of channels; track c[0]) { <option [value]="c[0]">{{ c[1] }}</option> }
              </select>
            </div>
            <div class="sn-field">
              <label for="pf-status">Preferencia</label>
              <select id="pf-status" formControlName="status">
                @for (s of statuses; track s[0]) { <option [value]="s[0]">{{ s[1] }}</option> }
              </select>
            </div>
            <div class="sn-field sn-field--wide">
              <label for="pf-source">Cómo se obtuvo</label>
              <select id="pf-source" formControlName="source">
                @for (s of sources; track s[0]) { <option [value]="s[0]">{{ s[1] }}</option> }
              </select>
            </div>
            <div class="sn-field sn-field--wide">
              <label for="pf-note">Nota (opcional)</label>
              <textarea id="pf-note" maxlength="300" formControlName="note"></textarea>
            </div>
          </div>
          <sn-sticky-actions>
            <button type="button" class="sn-btn sn-btn--ghost" (click)="formOpen.set(false)">Cancelar</button>
            <button type="submit" class="sn-btn sn-btn--gold" [disabled]="saving()">{{ saving() ? 'Guardando…' : 'Registrar' }}</button>
          </sn-sticky-actions>
        </form>
      </sn-sheet>
    }
  `,
})
export class PreferencesSectionComponent implements OnInit {
  private readonly api = inject(PatientsApi);
  private readonly fb = inject(FormBuilder);

  readonly patientId = input.required<string>();
  readonly canWrite = input(false);

  protected readonly channelLabels = COMM_CHANNEL_LABELS;
  protected readonly prefLabels = PREF_STATUS_LABELS;
  protected readonly sourceLabels = RECORD_CHANNEL_LABELS;
  protected readonly channels = Object.entries(COMM_CHANNEL_LABELS) as [CommChannel, string][];
  protected readonly statuses = Object.entries(PREF_STATUS_LABELS) as [PrefStatus, string][];
  protected readonly sources = Object.entries(RECORD_CHANNEL_LABELS) as [RecordChannel, string][];
  protected readonly formatDateTime = formatDateTime;

  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly current = signal<Record<CommChannel, CommunicationPreference | null>>({
    WHATSAPP: null,
    PHONE: null,
    EMAIL: null,
  });
  protected readonly history = signal<CommunicationPreference[]>([]);
  protected readonly formOpen = signal(false);
  protected readonly saving = signal(false);
  protected readonly formError = signal<string | null>(null);

  protected readonly form = this.fb.nonNullable.group({
    channel: this.fb.nonNullable.control<CommChannel>('WHATSAPP'),
    status: this.fb.nonNullable.control<PrefStatus>('OPT_IN'),
    source: this.fb.nonNullable.control<RecordChannel>('IN_PERSON'),
    note: [''],
  });

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.status.set('loading');
    this.api.communicationPreferences(this.patientId()).subscribe({
      next: (res) => {
        this.current.set(res.current);
        this.history.set(res.history);
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudieron cargar las preferencias de comunicación.'));
        this.status.set('error');
      },
    });
  }

  protected open(): void {
    this.form.reset({ channel: 'WHATSAPP', status: 'OPT_IN', source: 'IN_PERSON', note: '' });
    this.formError.set(null);
    this.formOpen.set(true);
  }

  protected save(): void {
    if (this.saving()) {
      return;
    }
    const v = this.form.getRawValue();
    const body: CommunicationPreferenceRequest = {
      channel: v.channel,
      status: v.status,
      source: v.source,
      note: v.note.trim() || null,
    };
    this.saving.set(true);
    this.formError.set(null);
    this.api.recordCommunicationPreference(this.patientId(), body).subscribe({
      next: () => {
        this.saving.set(false);
        this.formOpen.set(false);
        this.load();
      },
      error: (e) => {
        this.saving.set(false);
        this.formError.set(errorMessage(e, 'No se pudo registrar la preferencia.'));
      },
    });
  }
}
