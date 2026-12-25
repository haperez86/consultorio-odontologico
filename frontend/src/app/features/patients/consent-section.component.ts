import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { whileOpen } from '../../core/navigation/while-open';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { IconComponent } from '../../shared/ui/icon.component';
import { SheetComponent } from '../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { StatusBadgeComponent, BadgeTone } from '../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';
import { errorMessage } from '../../shared/util/http-errors';
import { formatDateTime } from '../../shared/util/format';
import {
  ConsentDecision,
  DECISION_LABELS,
  GIVEN_BY_LABELS,
  GivenBy,
  PrivacyConsent,
  PrivacyConsentRequest,
  RECORD_CHANNEL_LABELS,
  RecordChannel,
  RepresentativeResponse,
} from './patient.models';
import { PatientsApi } from './patients-api.service';

const TONES: Record<ConsentDecision, BadgeTone> = { ACCEPTED: 'ok', REJECTED: 'danger', REVOKED: 'warn' };

/**
 * Consentimiento de datos personales (RF-009, S4). Historial append-only: solo se agregan registros.
 * No contiene el texto de la política (lo define el consultorio): solo se registra su versión.
 * Es independiente de cualquier consentimiento de procedimiento (fuera de F1).
 */
@Component({
  selector: 'app-consent-section',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, IconComponent, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent],
  template: `
    <section class="section" aria-labelledby="consent-title">
      <div class="sn-page-head">
        <h3 id="consent-title">Consentimiento de datos</h3>
        @if (canWrite()) {
          <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" (click)="open()">Registrar<span class="sn-visually-hidden"> consentimiento</span></button>
        }
      </div>
      @switch (status()) {
        @case ('loading') { <sn-state kind="loading" message="Cargando consentimiento…" /> }
        @case ('error') { <sn-state kind="error" [message]="loadError()" (retry)="load()" /> }
        @default {
          @if (current(); as c) {
            <p class="now">
              <sn-status-badge [label]="decisionLabels[c.decision]" [tone]="tone(c)" />
              <span>Política versión <strong>{{ c.policyVersion }}</strong></span>
            </p>
            <p class="sn-hint">
              {{ channelLabels[c.channel] }} · lo dio {{ givenByLabels[c.givenBy].toLowerCase() }} ·
              <span class="date">{{ formatDateTime(c.grantedAt) }}</span> · registrado por {{ c.recordedByName }}
            </p>
          } @else {
            <p class="sn-hint">Sin consentimiento de datos registrado.</p>
          }
          @if (history().length > 1) {
            <details>
              <summary><sn-icon name="chevron-right" />Historial ({{ history().length }} registros)</summary>
              <ul>
                @for (h of history(); track h.id) {
                  <li>
                    {{ decisionLabels[h.decision] }} · versión {{ h.policyVersion }} · {{ channelLabels[h.channel] }} ·
                    <span class="date">{{ formatDateTime(h.grantedAt) }}</span> · {{ h.recordedByName }}
                    @if (h.evidenceNote) { <br /><span class="sn-hint">Evidencia: {{ h.evidenceNote }}</span> }
                  </li>
                }
              </ul>
            </details>
          }
        }
      }
    </section>

    @if (formOpen()) {
      <sn-sheet heading="Registrar consentimiento" (closed)="formOpen.set(false)">
        @if (formError(); as text) { <div class="sn-alert" role="alert">{{ text }}</div> }
        <p class="sn-hint">Se agrega un registro nuevo; los anteriores no se modifican.</p>
        <form [formGroup]="form" (ngSubmit)="save()" novalidate>
          <div class="sn-form-grid">
            <div class="sn-field">
              <label for="c-decision">Decisión</label>
              <select id="c-decision" formControlName="decision">
                @for (d of decisions; track d[0]) { <option [value]="d[0]">{{ d[1] }}</option> }
              </select>
            </div>
            <div class="sn-field">
              <label for="c-version">Versión de la política</label>
              <input id="c-version" type="text" maxlength="50" autocomplete="off" formControlName="policyVersion"
                [attr.aria-invalid]="touchedInvalid('policyVersion') ? 'true' : null" />
              @if (touchedInvalid('policyVersion')) { <p class="sn-error">Indica la versión (máximo 50 caracteres).</p> }
            </div>
            <div class="sn-field">
              <label for="c-channel">Canal</label>
              <select id="c-channel" formControlName="channel">
                @for (c of channels; track c[0]) { <option [value]="c[0]">{{ c[1] }}</option> }
              </select>
            </div>
            <div class="sn-field">
              <label for="c-givenby">Quién lo da</label>
              <select id="c-givenby" formControlName="givenBy">
                @for (g of givenBys; track g[0]) { <option [value]="g[0]">{{ g[1] }}</option> }
              </select>
            </div>
            @if (form.controls.givenBy.value === 'REPRESENTATIVE') {
              <div class="sn-field sn-field--wide">
                <label for="c-rep">Representante</label>
                <select id="c-rep" formControlName="representativeId"
                  [attr.aria-invalid]="touchedInvalid('representativeId') ? 'true' : null">
                  <option value="">Selecciona…</option>
                  @for (r of activeRepresentatives(); track r.id) { <option [value]="r.id">{{ r.fullName }} ({{ r.relationship }})</option> }
                </select>
                @if (activeRepresentatives().length === 0) {
                  <p class="sn-hint">No hay representantes vigentes. Regístralo primero en la sección Representantes.</p>
                }
                @if (touchedInvalid('representativeId')) { <p class="sn-error">Selecciona el representante.</p> }
              </div>
            }
            <div class="sn-field sn-field--wide">
              <label for="c-granted">Fecha y hora en que se otorgó (opcional, por defecto ahora)</label>
              <input id="c-granted" type="datetime-local" formControlName="grantedAt" />
            </div>
            <div class="sn-field sn-field--wide">
              <label for="c-note">Evidencia o nota (opcional)</label>
              <textarea id="c-note" maxlength="300" formControlName="evidenceNote"></textarea>
              <p class="sn-hint">Describe la evidencia (p. ej. formato físico archivado). No escribas datos de salud.</p>
            </div>
          </div>
          <sn-sticky-actions [inline]="true">
            <button type="button" class="sn-btn sn-btn--ghost" (click)="formOpen.set(false)">Cancelar</button>
            <button type="submit" class="sn-btn sn-btn--gold" [disabled]="saving()">{{ saving() ? 'Guardando…' : 'Registrar' }}</button>
          </sn-sticky-actions>
        </form>
      </sn-sheet>
    }
  `,
  styleUrl: './patient-section.scss',
})
export class ConsentSectionComponent implements OnInit {
  private readonly destroyRef = inject(DestroyRef);
  private readonly api = inject(PatientsApi);
  private readonly fb = inject(FormBuilder);

  readonly patientId = input.required<string>();
  readonly canWrite = input(false);
  /** Representantes del paciente (para "lo da un representante"). */
  readonly representatives = input<RepresentativeResponse[]>([]);

  protected readonly decisionLabels = DECISION_LABELS;
  protected readonly channelLabels = RECORD_CHANNEL_LABELS;
  protected readonly givenByLabels = GIVEN_BY_LABELS;
  protected readonly decisions = Object.entries(DECISION_LABELS) as [ConsentDecision, string][];
  protected readonly channels = Object.entries(RECORD_CHANNEL_LABELS) as [RecordChannel, string][];
  protected readonly givenBys = Object.entries(GIVEN_BY_LABELS) as [GivenBy, string][];
  protected readonly formatDateTime = formatDateTime;

  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly current = signal<PrivacyConsent | null>(null);
  protected readonly history = signal<PrivacyConsent[]>([]);
  protected readonly formOpen = signal(false);
  protected readonly saving = signal(false);
  protected readonly formError = signal<string | null>(null);

  protected readonly form = this.fb.nonNullable.group({
    decision: this.fb.nonNullable.control<ConsentDecision>('ACCEPTED'),
    policyVersion: ['', [Validators.required, Validators.maxLength(50)]],
    channel: this.fb.nonNullable.control<RecordChannel>('IN_PERSON'),
    givenBy: this.fb.nonNullable.control<GivenBy>('PATIENT'),
    representativeId: [''],
    grantedAt: [''],
    evidenceNote: ['', Validators.maxLength(300)],
  });

  ngOnInit(): void {
    this.load();
  }

  protected activeRepresentatives(): RepresentativeResponse[] {
    return this.representatives().filter((r) => r.active);
  }

  protected tone(c: PrivacyConsent): BadgeTone {
    return TONES[c.decision];
  }

  protected touchedInvalid(name: 'policyVersion' | 'representativeId'): boolean {
    const c = this.form.controls[name];
    if (name === 'representativeId') {
      return c.touched && this.form.controls.givenBy.value === 'REPRESENTATIVE' && !c.value;
    }
    return c.touched && c.invalid;
  }

  protected load(): void {
    this.status.set('loading');
    this.api.privacyConsents(this.patientId()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (res) => {
        this.current.set(res.current);
        this.history.set(res.history);
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudo cargar el consentimiento de datos.'));
        this.status.set('error');
      },
    });
  }

  protected open(): void {
    this.form.reset({ decision: 'ACCEPTED', policyVersion: '', channel: 'IN_PERSON', givenBy: 'PATIENT', representativeId: '', grantedAt: '', evidenceNote: '' });
    this.formError.set(null);
    this.formOpen.set(true);
  }

  protected save(): void {
    this.form.markAllAsTouched();
    const v = this.form.getRawValue();
    const needsRep = v.givenBy === 'REPRESENTATIVE';
    if (this.form.invalid || (needsRep && !v.representativeId) || this.saving()) {
      return;
    }
    const body: PrivacyConsentRequest = {
      decision: v.decision,
      policyVersion: v.policyVersion.trim(),
      channel: v.channel,
      givenBy: v.givenBy,
      representativeId: needsRep ? v.representativeId : null,
      grantedAt: v.grantedAt ? new Date(v.grantedAt).toISOString() : null,
      evidenceNote: v.evidenceNote.trim() || null,
    };
    this.saving.set(true);
    this.formError.set(null);
    this.api.recordPrivacyConsent(this.patientId(), body).pipe(whileOpen(this.destroyRef)).subscribe({
      next: () => {
        this.saving.set(false);
        this.formOpen.set(false);
        this.load();
      },
      error: (e) => {
        this.saving.set(false);
        this.formError.set(errorMessage(e, 'No se pudo registrar el consentimiento.'));
      },
    });
  }
}
