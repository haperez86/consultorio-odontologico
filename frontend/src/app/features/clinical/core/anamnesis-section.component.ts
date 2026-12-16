import { ChangeDetectionStrategy, Component, OnInit, inject, input, output, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { formatDateTime } from '../../../shared/util/format';
import { ClinicalRecordApi } from '../clinical-record.api';
import { AnamnesisRequest, AnamnesisResponse } from '../clinical-record.models';
import { AnamnesisViewComponent } from './anamnesis-view.component';
import { clinicalError, textOrUndefined } from './clinical-errors';

const TEXT_FIELDS = [
  'chiefComplaint',
  'currentIllness',
  'medicalHistory',
  'surgicalHistory',
  'familyHistory',
  'dentalHistory',
  'habits',
  'occupation',
] as const;

/**
 * Anamnesis (RF-020/021/022): current version, version history and "edit = new version".
 * The editor splits the fields into collapsible blocks instead of one giant form.
 */
@Component({
  selector: 'sn-anamnesis-section',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, SheetComponent, StateMessageComponent, StickyActionsComponent, AnamnesisViewComponent],
  template: `
    <section class="sn-card sn-card--flat sn-section" aria-labelledby="anamnesis-title">
      <div class="sn-page-head">
        <h2 id="anamnesis-title">
          Anamnesis @if (data()?.current; as c) { <span class="sn-hint">· versión {{ c.version }}</span> }
        </h2>
        @if (canWrite()) {
          <button type="button" class="sn-btn sn-btn--gold sn-btn--sm" (click)="openEditor()">
            {{ data()?.current ? 'Editar (nueva versión)' : 'Registrar anamnesis' }}
          </button>
        }
      </div>
      @switch (status()) {
        @case ('loading') { <sn-state kind="loading" message="Cargando anamnesis…" /> }
        @case ('error') { <sn-state kind="error" [message]="loadError()" (retry)="load()" /> }
        @default {
          @if (data()?.current; as c) {
            <p class="sn-hint">Registrada el {{ formatDateTime(c.createdAt) }} por {{ c.author.displayName }}</p>
            <sn-anamnesis-view [data]="c" [expanded]="true" />
          } @else {
            <sn-state kind="empty" message="Aún no hay anamnesis registrada para este paciente." />
          }
          @if (data()?.history?.length; as n) {
            <details class="sn-block">
              <summary>Historial de versiones ({{ n }})</summary>
              <div class="sn-block__body">
                <ul class="sn-version-list">
                  @for (v of data()!.history; track v.id) {
                    <li>
                      <details>
                        <summary class="sn-version-list__summary">
                          Versión {{ v.version }} · {{ formatDateTime(v.createdAt) }} · {{ v.author.displayName }}
                        </summary>
                        <sn-anamnesis-view [data]="v" [expanded]="true" />
                      </details>
                    </li>
                  }
                </ul>
              </div>
            </details>
          }
        }
      }
    </section>

    @if (editorOpen()) {
      <sn-sheet heading="Anamnesis: nueva versión" (closed)="editorOpen.set(false)">
        <p class="sn-hint">Guardar crea una versión nueva; las anteriores se conservan.</p>
        @if (formError(); as text) { <div class="sn-alert" role="alert">{{ text }}</div> }
        <form [formGroup]="form" (ngSubmit)="save()" novalidate>
          <details class="sn-block" open>
            <summary>Motivo de consulta y enfermedad actual</summary>
            <div class="sn-block__body">
              <div class="sn-field"><label for="an-chief">Motivo de consulta</label>
                <textarea id="an-chief" formControlName="chiefComplaint" maxlength="4000"></textarea></div>
              <div class="sn-field"><label for="an-ill">Enfermedad actual</label>
                <textarea id="an-ill" formControlName="currentIllness" maxlength="4000"></textarea></div>
            </div>
          </details>
          <details class="sn-block">
            <summary>Antecedentes</summary>
            <div class="sn-block__body">
              <div class="sn-field"><label for="an-med">Médicos</label>
                <textarea id="an-med" formControlName="medicalHistory" maxlength="4000"></textarea></div>
              <div class="sn-field"><label for="an-sur">Quirúrgicos</label>
                <textarea id="an-sur" formControlName="surgicalHistory" maxlength="4000"></textarea></div>
              <div class="sn-field"><label for="an-fam">Familiares</label>
                <textarea id="an-fam" formControlName="familyHistory" maxlength="4000"></textarea></div>
              <div class="sn-field"><label for="an-den">Odontológicos</label>
                <textarea id="an-den" formControlName="dentalHistory" maxlength="4000"></textarea></div>
            </div>
          </details>
          <details class="sn-block">
            <summary>Hábitos y ocupación</summary>
            <div class="sn-block__body">
              <div class="sn-field"><label for="an-hab">Hábitos</label>
                <textarea id="an-hab" formControlName="habits" maxlength="4000"></textarea></div>
              <div class="sn-field"><label for="an-occ">Ocupación</label>
                <input id="an-occ" formControlName="occupation" maxlength="300" /></div>
            </div>
          </details>
          <details class="sn-block">
            <summary>Condiciones y embarazo</summary>
            <div class="sn-block__body">
              <div class="sn-field">
                <label for="an-cond">Condición a vigilar (máx. 100 caracteres)</label>
                <div class="sn-inline-add">
                  <input id="an-cond" [formControl]="conditionDraft" maxlength="100" (keydown.enter)="$event.preventDefault(); addCondition()" />
                  <button type="button" class="sn-btn sn-btn--ghost" (click)="addCondition()">Agregar</button>
                </div>
              </div>
              @if (conditions().length > 0) {
                <ul class="sn-chips">
                  @for (c of conditions(); track c) {
                    <li class="sn-chip">
                      {{ c }}
                      <button type="button" class="sn-chip__remove" [attr.aria-label]="'Quitar ' + c" (click)="removeCondition(c)">✕</button>
                    </li>
                  }
                </ul>
              }
              @if (conditionsError(); as text) { <p class="sn-error">{{ text }}</p> }
              <div class="sn-field">
                <label for="an-preg">Semanas de embarazo (1 a 45, si aplica)</label>
                <input id="an-preg" type="number" inputmode="numeric" min="1" max="45" formControlName="pregnancyWeeks" />
                @if (form.controls.pregnancyWeeks.invalid) { <p class="sn-error">Indica un valor entre 1 y 45.</p> }
              </div>
            </div>
          </details>
          <sn-sticky-actions>
            <button type="button" class="sn-btn sn-btn--ghost" (click)="editorOpen.set(false)">Cancelar</button>
            <button type="submit" class="sn-btn sn-btn--gold" [disabled]="busy()">Guardar nueva versión</button>
          </sn-sticky-actions>
        </form>
      </sn-sheet>
    }
  `,
  styles: `
    .sn-inline-add { display: flex; gap: var(--sn-space-2); }
    .sn-chip__remove { min-width: 44px; min-height: 44px; margin: -0.5rem -0.7rem -0.5rem 0; border: 0; background: transparent; color: inherit; font: inherit; cursor: pointer; }
    .sn-version-list { list-style: none; margin: 0; padding: 0; }
    .sn-version-list__summary { min-height: 44px; display: flex; align-items: center; cursor: pointer; font-weight: 600; }
  `,
})
export class AnamnesisSectionComponent implements OnInit {
  private readonly api = inject(ClinicalRecordApi);
  private readonly fb = inject(FormBuilder);

  readonly patientId = input.required<string>();
  readonly canWrite = input(false);
  readonly changed = output<void>();

  protected readonly formatDateTime = formatDateTime;
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly data = signal<AnamnesisResponse | null>(null);
  protected readonly editorOpen = signal(false);
  protected readonly formError = signal<string | null>(null);
  protected readonly conditionsError = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly conditions = signal<string[]>([]);
  protected readonly conditionDraft = this.fb.nonNullable.control('');

  protected readonly form = this.fb.group({
    chiefComplaint: this.fb.nonNullable.control(''),
    currentIllness: this.fb.nonNullable.control(''),
    medicalHistory: this.fb.nonNullable.control(''),
    surgicalHistory: this.fb.nonNullable.control(''),
    familyHistory: this.fb.nonNullable.control(''),
    dentalHistory: this.fb.nonNullable.control(''),
    habits: this.fb.nonNullable.control(''),
    occupation: this.fb.nonNullable.control(''),
    pregnancyWeeks: this.fb.control<number | null>(null, [Validators.min(1), Validators.max(45)]),
  });

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.status.set('loading');
    this.api.anamnesis(this.patientId()).subscribe({
      next: (d) => {
        this.data.set(d);
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(clinicalError(e, 'No se pudo cargar la anamnesis.'));
        this.status.set('error');
      },
    });
  }

  protected openEditor(): void {
    const c = this.data()?.current;
    this.form.reset({
      chiefComplaint: c?.chiefComplaint ?? '',
      currentIllness: c?.currentIllness ?? '',
      medicalHistory: c?.medicalHistory ?? '',
      surgicalHistory: c?.surgicalHistory ?? '',
      familyHistory: c?.familyHistory ?? '',
      dentalHistory: c?.dentalHistory ?? '',
      habits: c?.habits ?? '',
      occupation: c?.occupation ?? '',
      pregnancyWeeks: c?.pregnancyWeeks ?? null,
    });
    this.conditions.set([...(c?.conditions ?? [])]);
    this.conditionDraft.reset('');
    this.formError.set(null);
    this.conditionsError.set(null);
    this.editorOpen.set(true);
  }

  protected addCondition(): void {
    const value = this.conditionDraft.value.trim();
    if (!value) {
      return;
    }
    if (this.conditions().length >= 30) {
      this.conditionsError.set('Se permiten hasta 30 condiciones.');
      return;
    }
    if (!this.conditions().includes(value)) {
      this.conditions.update((list) => [...list, value]);
    }
    this.conditionsError.set(null);
    this.conditionDraft.reset('');
  }

  protected removeCondition(value: string): void {
    this.conditions.update((list) => list.filter((c) => c !== value));
  }

  protected save(): void {
    if (this.busy()) {
      return;
    }
    this.addCondition();
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const raw = this.form.getRawValue();
    const body: AnamnesisRequest = {};
    for (const key of TEXT_FIELDS) {
      body[key] = textOrUndefined(raw[key]);
    }
    if (this.conditions().length > 0) {
      body.conditions = this.conditions();
    }
    if (raw.pregnancyWeeks) {
      body.pregnancyWeeks = raw.pregnancyWeeks;
    }
    const hasContent = TEXT_FIELDS.some((k) => body[k]) || !!body.conditions || !!body.pregnancyWeeks;
    if (!hasContent) {
      this.formError.set('Completa al menos un campo para guardar una nueva versión.');
      return;
    }
    this.formError.set(null);
    this.busy.set(true);
    this.api.saveAnamnesis(this.patientId(), body).subscribe({
      next: () => {
        this.busy.set(false);
        this.editorOpen.set(false);
        this.load();
        this.changed.emit();
      },
      error: (e) => {
        this.busy.set(false);
        this.formError.set(clinicalError(e, 'No se pudo guardar la anamnesis.'));
      },
    });
  }
}
