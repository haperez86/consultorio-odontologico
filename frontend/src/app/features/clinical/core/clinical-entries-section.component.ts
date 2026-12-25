import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { UnsavedChanges } from '../../../core/navigation/unsaved-changes.service';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { UnsavedChangesComponent } from '../../../shared/ui/unsaved-changes.component';
import { formatDateTime } from '../../../shared/util/format';
import { ClinicalRecordApi } from '../clinical-record.api';
import { Allergy, EntryKind, Medication } from '../clinical-record.models';
import { clinicalError, isUncertain, textOrUndefined, writeFailure } from './clinical-errors';
import { ClinicalWrite, ClinicalWrites, WriteNotice } from './clinical-writes.service';

interface EntryView {
  id: string;
  name: string;
  detail: string | null;
  notes: string | null;
  createdAt: string;
  author: string;
  endedAt: string | null;
  endReason: string | null;
}

/** What a write was sent for: a new entry, or the end of an existing one. */
type EntryContext = { add: { name: string; detail: string; notes: string } } | { end: EntryView; reason: string };

const COPY: Record<EntryKind, { title: string; add: string; empty: string; name: string; detail: string; singular: string }> = {
  allergies: {
    title: 'Alergias',
    add: 'Agregar alergia',
    empty: 'Sin alergias registradas.',
    name: 'Sustancia',
    detail: 'Reacción',
    singular: 'la alergia',
  },
  medications: {
    title: 'Medicamentos',
    add: 'Agregar medicamento',
    empty: 'Sin medicamentos registrados.',
    name: 'Medicamento',
    detail: 'Dosis',
    singular: 'el medicamento',
  },
};

/** Allergies or medications of the record: add and end (never delete). */
@Component({
  selector: 'sn-clinical-entries-section',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent, UnsavedChangesComponent],
  template: `
    <section class="sn-card sn-card--flat sn-section" [attr.aria-labelledby]="kind() + '-title'">
      <div class="sn-page-head">
        <h2 [id]="kind() + '-title'">{{ copy().title }}</h2>
        @if (canWrite()) {
          <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" (click)="openAdd()">{{ copy().add }}</button>
        }
      </div>
      <label class="sn-check">
        <input type="checkbox" [checked]="showEnded()" (change)="toggleEnded($any($event.target).checked)" />
        Mostrar finalizadas
      </label>
      @switch (status()) {
        @case ('loading') { <sn-state kind="loading" [message]="'Cargando ' + copy().title.toLowerCase() + '…'" /> }
        @case ('error') { <sn-state kind="error" [message]="loadError()" (retry)="load()" /> }
        @default {
          @if (entries().length === 0) {
            <sn-state kind="empty" [message]="copy().empty" />
          } @else {
            <ul class="sn-cards sn-cards--always">
              @for (e of entries(); track e.id) {
                <li class="sn-item-card">
                  <h3>
                    {{ e.name }}
                    @if (e.endedAt) { <sn-status-badge label="Finalizada" tone="muted" /> }
                    @else { <sn-status-badge label="Vigente" tone="warn" /> }
                  </h3>
                  @if (e.detail) { <p>{{ copy().detail }}: {{ e.detail }}</p> }
                  @if (e.notes) { <p class="sn-prewrap">{{ e.notes }}</p> }
                  <p class="sn-hint">Registrada {{ formatDateTime(e.createdAt) }} por {{ e.author }}</p>
                  @if (e.endedAt) {
                    <p class="sn-hint">Finalizada {{ formatDateTime(e.endedAt) }}. Motivo: {{ e.endReason }}</p>
                  }
                  @if (canWrite() && !e.endedAt) {
                    <div class="sn-item-card__actions">
                      <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" (click)="openEnd(e)">Finalizar</button>
                    </div>
                  }
                </li>
              }
            </ul>
          }
        }
      }
    </section>

    @if (addOpen()) {
      <sn-sheet [heading]="copy().add" (closed)="closeForm()">
        @if (formError(); as text) { <div class="sn-alert" role="alert">{{ text }}</div> }
        <form [formGroup]="addForm" (ngSubmit)="add()" novalidate>
          <fieldset class="sn-lock" [disabled]="busy()">
          <div class="sn-field">
            <label [for]="kind() + '-name'">{{ copy().name }} (obligatorio)</label>
            <input [id]="kind() + '-name'" formControlName="name" maxlength="150"
              [attr.aria-invalid]="addForm.controls.name.touched && addForm.controls.name.invalid ? 'true' : null" />
            @if (addForm.controls.name.touched && addForm.controls.name.invalid) {
              <p class="sn-error">Indica el nombre (hasta 150 caracteres).</p>
            }
          </div>
          <div class="sn-field">
            <label [for]="kind() + '-detail'">{{ copy().detail }}</label>
            <input [id]="kind() + '-detail'" formControlName="detail" maxlength="300" />
          </div>
          <div class="sn-field">
            <label [for]="kind() + '-notes'">Notas</label>
            <textarea [id]="kind() + '-notes'" formControlName="notes" maxlength="1000"></textarea>
          </div>
          </fieldset>
          <sn-sticky-actions>
            <button type="button" class="sn-btn sn-btn--ghost" (click)="closeForm()">Cancelar</button>
            <button type="submit" class="sn-btn sn-btn--gold" [disabled]="busy()">{{ busy() ? 'Guardando…' : 'Guardar' }}</button>
          </sn-sticky-actions>
        </form>
      </sn-sheet>
    }

    @if (ending(); as target) {
      <sn-sheet [heading]="'Finalizar ' + copy().singular" (closed)="closeForm()">
        <p>Se finaliza <strong>{{ target.name }}</strong>; queda en el historial y no se elimina.</p>
        @if (formError(); as text) { <div class="sn-alert" role="alert">{{ text }}</div> }
        <form (submit)="$event.preventDefault(); end()" novalidate>
          <div class="sn-field">
            <label [for]="kind() + '-reason'">Motivo (5 a 300 caracteres)</label>
            <textarea [id]="kind() + '-reason'" [formControl]="endReason" [readOnly]="busy()" maxlength="300"
              [attr.aria-invalid]="endReason.touched && endReason.invalid ? 'true' : null"></textarea>
            @if (endReason.touched && endReason.invalid) { <p class="sn-error">Indica un motivo de al menos 5 caracteres.</p> }
          </div>
          <sn-sticky-actions>
            <button type="button" class="sn-btn sn-btn--ghost" (click)="closeForm()">Cancelar</button>
            <button type="submit" class="sn-btn sn-btn--gold" [disabled]="busy()">{{ busy() ? 'Guardando…' : 'Finalizar' }}</button>
          </sn-sticky-actions>
        </form>
      </sn-sheet>
    }
    <sn-unsaved-changes [changed]="hasChanges" [saving]="busy()" reported [message]="'Hay datos de ' + copy().singular + ' sin guardar. Si sales, se perderán.'" />
  `,
  styles: `
    .sn-cards--always { display: grid; gap: var(--sn-space-3); list-style: none; margin: 0; padding: 0; }
  `,
})
export class ClinicalEntriesSectionComponent implements OnInit {
  private readonly destroyRef = inject(DestroyRef);
  private readonly api = inject(ClinicalRecordApi);
  private readonly unsaved = inject(UnsavedChanges);
  private readonly writes = inject(ClinicalWrites);
  private readonly fb = inject(FormBuilder);

  readonly patientId = input.required<string>();
  readonly kind = input.required<EntryKind>();
  readonly canWrite = input(false);
  readonly changed = output<void>();

  protected readonly copy = computed(() => COPY[this.kind()]);
  protected readonly formatDateTime = formatDateTime;
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly entries = signal<EntryView[]>([]);
  protected readonly showEnded = signal(false);
  protected readonly addOpen = signal(false);
  protected readonly ending = signal<EntryView | null>(null);
  protected readonly formError = signal<string | null>(null);
  protected readonly busy = signal(false);

  protected readonly addForm = this.fb.nonNullable.group({
    name: ['', [Validators.required, Validators.maxLength(150)]],
    detail: [''],
    notes: [''],
  });
  protected readonly endReason = this.fb.nonNullable.control('', [
    Validators.required,
    Validators.minLength(5),
    Validators.maxLength(300),
  ]);
  protected readonly hasChanges = () =>
    this.busy() ||
    (this.addOpen() && Object.values(this.addForm.getRawValue()).some((v) => v.trim() !== '')) ||
    (!!this.ending() && this.endReason.value.trim() !== '');

  private sent: ClinicalWrite<EntryContext> | null = null;

  constructor() {
    effect(() => {
      const notice = this.writes.takeResume(this.kind(), this.patientId());
      if (notice) {
        untracked(() => this.restore(notice));
      }
    });
    this.writes.settledLate(this.patientId).subscribe(({ write, state }) => {
      if (write.form === this.kind()) {
        if (write === this.sent && state === 'saved') {
          this.hideForms(); // it had been left as unconfirmed
        }
        this.load();
      }
    });
  }

  ngOnInit(): void {
    this.load();
  }

  protected toggleEnded(value: boolean): void {
    this.showEnded.set(value);
    this.load();
  }

  protected load(): void {
    this.status.set('loading');
    this.api.entries<Allergy | Medication>(this.patientId(), this.kind(), !this.showEnded()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (list) => {
        this.entries.set(list.map((e) => this.toView(e)));
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(clinicalError(e, 'No se pudo cargar la lista.'));
        this.status.set('error');
      },
    });
  }

  private toView(e: Allergy | Medication): EntryView {
    const isAllergy = 'substance' in e;
    return {
      id: e.id,
      name: isAllergy ? e.substance : e.name,
      detail: isAllergy ? e.reaction : e.dose,
      notes: e.notes,
      createdAt: e.createdAt,
      author: e.author.displayName,
      endedAt: e.endedAt,
      endReason: e.endReason,
    };
  }

  protected openAdd(): void {
    this.addForm.reset({ name: '', detail: '', notes: '' });
    this.formError.set(null);
    this.addOpen.set(true);
  }

  /** Only one of the two sheets can be open. */
  protected closeForm(): void {
    this.unsaved.whenCanClose(() => {
      this.writes.detach(this.sent);
      this.sent = null;
      this.busy.set(false);
      this.hideForms();
    });
  }

  private hideForms(): void {
    this.addOpen.set(false);
    this.ending.set(null);
  }

  /** Back from a notice: the same form, with what was typed and the reason it was not saved. */
  private restore(notice: WriteNotice): void {
    const context = notice.write.context as EntryContext;
    this.writes.dismiss(notice);
    if ('add' in context) {
      this.openAdd();
      this.addForm.setValue(context.add);
    } else {
      this.openEnd(context.end);
      this.endReason.setValue(context.reason);
    }
    this.formError.set(notice.state === 'uncertain' ? writeFailure(null, '') : notice.reason);
  }

  private identify(context: EntryContext): ClinicalWrite<EntryContext> {
    const one = this.kind() === 'allergies' ? 'alergia' : 'medicamento';
    const what = 'end' in context ? `finalización de ${this.copy().singular}` : `${one} ${this.kind() === 'allergies' ? 'nueva' : 'nuevo'}`;
    return (this.sent = { patientId: this.patientId(), section: 'anamnesis', form: this.kind(), what, context });
  }

  protected add(): void {
    if (this.addForm.invalid || this.busy()) {
      this.addForm.markAllAsTouched();
      return;
    }
    const v = this.addForm.getRawValue();
    const body =
      this.kind() === 'allergies'
        ? { substance: v.name.trim(), reaction: textOrUndefined(v.detail), notes: textOrUndefined(v.notes) }
        : { name: v.name.trim(), dose: textOrUndefined(v.detail), notes: textOrUndefined(v.notes) };
    this.busy.set(true);
    this.api.addEntry(this.patientId(), this.kind(), body).pipe(this.writes.track(this.identify({ add: v }), this.destroyRef)).subscribe({
      next: () => {
        this.busy.set(false);
        this.addOpen.set(false);
        this.load();
        this.changed.emit();
      },
      error: (e) => {
        this.busy.set(false);
        this.formError.set(writeFailure(e, clinicalError(e, 'No se pudo guardar el registro.')));
        if (isUncertain(e)) {
          this.load(); // reads only: shows whether it is already there
        }
      },
    });
  }

  protected openEnd(entry: EntryView): void {
    this.endReason.reset('');
    this.formError.set(null);
    this.ending.set(entry);
  }

  protected end(): void {
    const target = this.ending();
    this.endReason.markAsTouched();
    if (!target || this.endReason.invalid || this.busy()) {
      return;
    }
    this.busy.set(true);
    const write = this.identify({ end: target, reason: this.endReason.value });
    this.api.endEntry(this.patientId(), this.kind(), target.id, this.endReason.value.trim()).pipe(this.writes.track(write, this.destroyRef)).subscribe({
      next: () => {
        this.busy.set(false);
        this.ending.set(null);
        this.load();
        this.changed.emit();
      },
      error: (e) => {
        this.busy.set(false);
        this.formError.set(writeFailure(e, clinicalError(e, 'No se pudo finalizar el registro.')));
        if (isUncertain(e)) {
          this.load(); // reads only: shows whether it is already there
        }
      },
    });
  }
}
