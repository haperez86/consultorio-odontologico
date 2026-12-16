import { ChangeDetectionStrategy, Component, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { formatDateTime } from '../../../shared/util/format';
import { ClinicalRecordApi } from '../clinical-record.api';
import { Allergy, EntryKind, Medication } from '../clinical-record.models';
import { clinicalError, textOrUndefined } from './clinical-errors';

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
  imports: [ReactiveFormsModule, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent],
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
      <sn-sheet [heading]="copy().add" (closed)="addOpen.set(false)">
        @if (formError(); as text) { <div class="sn-alert" role="alert">{{ text }}</div> }
        <form [formGroup]="addForm" (ngSubmit)="add()" novalidate>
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
          <sn-sticky-actions>
            <button type="button" class="sn-btn sn-btn--ghost" (click)="addOpen.set(false)">Cancelar</button>
            <button type="submit" class="sn-btn sn-btn--gold" [disabled]="busy()">Guardar</button>
          </sn-sticky-actions>
        </form>
      </sn-sheet>
    }

    @if (ending(); as target) {
      <sn-sheet [heading]="'Finalizar ' + copy().singular" (closed)="ending.set(null)">
        <p>Se finaliza <strong>{{ target.name }}</strong>; queda en el historial y no se elimina.</p>
        @if (formError(); as text) { <div class="sn-alert" role="alert">{{ text }}</div> }
        <form (submit)="$event.preventDefault(); end()" novalidate>
          <div class="sn-field">
            <label [for]="kind() + '-reason'">Motivo (5 a 300 caracteres)</label>
            <textarea [id]="kind() + '-reason'" [formControl]="endReason" maxlength="300"
              [attr.aria-invalid]="endReason.touched && endReason.invalid ? 'true' : null"></textarea>
            @if (endReason.touched && endReason.invalid) { <p class="sn-error">Indica un motivo de al menos 5 caracteres.</p> }
          </div>
          <sn-sticky-actions>
            <button type="button" class="sn-btn sn-btn--ghost" (click)="ending.set(null)">Cancelar</button>
            <button type="submit" class="sn-btn sn-btn--gold" [disabled]="busy()">Finalizar</button>
          </sn-sticky-actions>
        </form>
      </sn-sheet>
    }
  `,
  styles: `
    .sn-check { display: flex; align-items: center; gap: var(--sn-space-2); min-height: 44px; }
    .sn-check input { width: 1.25rem; height: 1.25rem; }
    .sn-cards--always { display: grid; gap: var(--sn-space-3); list-style: none; margin: 0; padding: 0; }
  `,
})
export class ClinicalEntriesSectionComponent implements OnInit {
  private readonly api = inject(ClinicalRecordApi);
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

  ngOnInit(): void {
    this.load();
  }

  protected toggleEnded(value: boolean): void {
    this.showEnded.set(value);
    this.load();
  }

  protected load(): void {
    this.status.set('loading');
    this.api.entries<Allergy | Medication>(this.patientId(), this.kind(), !this.showEnded()).subscribe({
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
    this.api.addEntry(this.patientId(), this.kind(), body).subscribe({
      next: () => {
        this.busy.set(false);
        this.addOpen.set(false);
        this.load();
        this.changed.emit();
      },
      error: (e) => {
        this.busy.set(false);
        this.formError.set(clinicalError(e, 'No se pudo guardar el registro.'));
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
    this.api.endEntry(this.patientId(), this.kind(), target.id, this.endReason.value.trim()).subscribe({
      next: () => {
        this.busy.set(false);
        this.ending.set(null);
        this.load();
        this.changed.emit();
      },
      error: (e) => {
        this.busy.set(false);
        this.formError.set(clinicalError(e, 'No se pudo finalizar el registro.'));
      },
    });
  }
}
