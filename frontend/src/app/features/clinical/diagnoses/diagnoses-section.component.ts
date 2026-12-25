import { ChangeDetectionStrategy, Component, DestroyRef, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { UnsavedChanges } from '../../../core/navigation/unsaved-changes.service';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ClinicTimezone } from '../../agenda/clinic-timezone.service';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { UnsavedChangesComponent } from '../../../shared/ui/unsaved-changes.component';
import { formatDateTime } from '../../../shared/util/format';
import { ALL_TEETH } from '../odontogram/odontogram.models';
import { isUncertain, writeFailure } from '../core/clinical-errors';
import { ClinicalWrite, ClinicalWrites, WriteNotice } from '../core/clinical-writes.service';
import { sameValues } from '../core/form-changes';
import { writeErrorMessage } from './clinical-errors';
import { DiagnosesApi } from './diagnoses.api';
import {
  DIAGNOSIS_FILTERS,
  DIAGNOSIS_STATUS_LABELS,
  DiagnosisEntry,
  DiagnosisFilter,
  DiagnosisStatus,
} from './diagnoses.models';

type LoadStatus = 'loading' | 'ready' | 'error';
type Mode = { kind: 'create' } | { kind: 'revise'; entry: DiagnosisEntry } | null;

/** Diagnosis a write was sent for, and what the form said. `mode` null = marked as resolved from the list. */
interface DiagnosisContext {
  mode: Mode;
  values: { description: string; toothCode: string; status: DiagnosisStatus };
}

/** Diagnoses written by the professional (RF-026): never generated; every change is a new entry. */
@Component({
  selector: 'sn-diagnoses-section',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent, UnsavedChangesComponent],
  templateUrl: './diagnoses-section.component.html',
  styleUrl: './diagnoses-section.component.scss',
})
export class DiagnosesSectionComponent {
  private readonly destroyRef = inject(DestroyRef);
  private readonly api = inject(DiagnosesApi);
  private readonly unsaved = inject(UnsavedChanges);
  private readonly writes = inject(ClinicalWrites);
  private readonly fb = inject(FormBuilder).nonNullable;
  private readonly zone = inject(ClinicTimezone).zone;

  readonly patientId = input.required<string>();
  /** Id of the OPEN encounter being worked on; null = read-only. */
  readonly openEncounterId = input<string | null>(null);
  readonly canWrite = input(false);
  /** Emitted after any successful write so the host can refresh its summary. */
  readonly changed = output<void>();

  protected readonly filters = DIAGNOSIS_FILTERS;
  protected readonly teeth = ALL_TEETH;
  protected readonly filter = signal<DiagnosisFilter>('ACTIVE');
  protected readonly status = signal<LoadStatus>('loading');
  protected readonly items = signal<DiagnosisEntry[]>([]);
  protected readonly mode = signal<Mode>(null);
  protected readonly saving = signal(false);
  protected readonly formError = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly actionError = signal<string | null>(null);
  protected readonly historyOf = signal<{ id: string; status: LoadStatus; items: DiagnosisEntry[] } | null>(null);
  protected readonly canRecord = computed(() => this.canWrite() && !!this.openEncounterId());

  protected readonly form = this.fb.group({
    description: ['', [Validators.required, Validators.maxLength(2000)]],
    toothCode: [''],
    status: ['ACTIVE' as DiagnosisStatus],
  });
  private sent: ClinicalWrite | null = null;
  /** What the form said when it was opened. */
  private opened = this.form.getRawValue();
  protected readonly hasChanges = () => this.saving() || (!!this.mode() && !sameValues(this.form.getRawValue(), this.opened));

  constructor() {
    effect(() => {
      this.patientId();
      this.filter();
      untracked(() => this.load());
    });
    effect(() => {
      const notice = this.writes.takeResume('diagnosis', this.patientId());
      if (notice) {
        untracked(() => this.restore(notice));
      }
    });
    this.writes.settledLate(this.patientId).subscribe(({ write, state }) => {
      if (write.form === 'diagnosis') {
        if (write === this.sent && state === 'saved') {
          this.mode.set(null); // it had been left as unconfirmed
        }
        this.load();
      }
    });
  }

  protected load(): void {
    this.status.set('loading');
    this.api.list(this.patientId(), this.filter()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (list) => {
        this.items.set(list);
        this.status.set('ready');
      },
      error: () => this.status.set('error'),
    });
  }

  protected statusLabel(s: DiagnosisStatus): string {
    return DIAGNOSIS_STATUS_LABELS[s];
  }

  protected tone(s: DiagnosisStatus): 'warn' | 'ok' {
    return s === 'ACTIVE' ? 'warn' : 'ok';
  }

  protected when(iso: string): string {
    return formatDateTime(iso, this.zone());
  }

  protected openCreate(): void {
    this.openForm({ kind: 'create' }, { description: '', toothCode: '', status: 'ACTIVE' });
  }

  protected openRevise(entry: DiagnosisEntry): void {
    this.openForm({ kind: 'revise', entry }, { description: entry.description, toothCode: '', status: entry.status });
  }

  private openForm(mode: Mode, values: typeof this.opened): void {
    this.form.reset(values);
    this.opened = values;
    this.formError.set(null);
    this.mode.set(mode);
  }

  protected closeForm(): void {
    this.unsaved.whenCanClose(() => {
      this.writes.detach(this.sent);
      this.sent = null;
      this.saving.set(false);
      this.mode.set(null);
    });
  }

  /** Back from a notice: the same form, with what was typed and the reason it was not saved. */
  private restore(notice: WriteNotice): void {
    const { mode, values } = notice.write.context as DiagnosisContext;
    const text = notice.state === 'uncertain' ? writeFailure(null, '') : notice.reason;
    this.writes.dismiss(notice);
    if (!mode) {
      this.actionError.set(text);
      return;
    }
    if (mode.kind === 'revise') {
      this.openRevise(mode.entry);
    } else {
      this.openCreate();
    }
    this.form.setValue(values);
    this.formError.set(text);
  }

  private identify(what: string, context: DiagnosisContext): ClinicalWrite {
    return (this.sent = { patientId: this.patientId(), section: 'diagnosticos', form: 'diagnosis', what, context, typed: context.mode !== null });
  }

  protected submit(): void {
    const mode = this.mode();
    const encounterId = this.openEncounterId();
    if (!mode || !encounterId || !this.canWrite() || this.saving()) {
      return;
    }
    if (this.form.invalid || this.form.controls.description.value.trim() === '') {
      this.form.markAllAsTouched();
      return;
    }
    const v = this.form.getRawValue();
    const description = v.description.trim();
    this.saving.set(true);
    this.formError.set(null);
    if (mode.kind === 'revise' && description === mode.entry.description && v.status === mode.entry.status) {
      this.saving.set(false);
      this.formError.set('No hiciste cambios al diagnóstico.');
      return;
    }
    const request =
      mode.kind === 'create'
        ? this.api.create(this.patientId(), {
            encounterId,
            description,
            ...(v.toothCode ? { toothCode: Number(v.toothCode) } : {}),
          })
        : this.api.revise(this.patientId(), mode.entry.id, {
            encounterId,
            ...(description !== mode.entry.description ? { description } : {}),
            ...(v.status !== mode.entry.status ? { status: v.status } : {}),
          });
    const write = this.identify(mode.kind === 'create' ? 'diagnóstico nuevo' : 'revisión de un diagnóstico', { mode, values: v });
    request.pipe(this.writes.track(write, this.destroyRef)).subscribe({
      next: () => this.afterWrite(mode.kind === 'create' ? 'Diagnóstico registrado.' : 'Diagnóstico actualizado.'),
      error: (error) => {
        this.saving.set(false);
        this.formError.set(writeFailure(error, writeErrorMessage(error, 'No se pudo guardar el diagnóstico. Inténtalo de nuevo.')));
        if (isUncertain(error)) {
          this.load(); // reads only: shows whether it is already there
        }
      },
    });
  }

  /** Marks an active diagnosis as resolved (a new entry that replaces the current one). */
  protected resolve(entry: DiagnosisEntry): void {
    const encounterId = this.openEncounterId();
    if (!encounterId || !this.canWrite() || this.saving()) {
      return;
    }
    this.saving.set(true);
    this.actionError.set(null);
    const write = this.identify('cambio de estado de un diagnóstico', {
      mode: null,
      values: { description: entry.description, toothCode: '', status: 'RESOLVED' },
    });
    this.api.revise(this.patientId(), entry.id, { encounterId, status: 'RESOLVED' }).pipe(this.writes.track(write, this.destroyRef)).subscribe({
      next: () => this.afterWrite('Diagnóstico marcado como resuelto.'),
      error: (error) => {
        this.saving.set(false);
        this.actionError.set(writeFailure(error, writeErrorMessage(error, 'No se pudo actualizar el diagnóstico.')));
        this.load();
      },
    });
  }

  private afterWrite(message: string): void {
    this.saving.set(false);
    this.mode.set(null);
    this.historyOf.set(null);
    this.actionError.set(null);
    this.notice.set(message);
    this.load();
    this.changed.emit();
  }

  protected toggleHistory(entry: DiagnosisEntry): void {
    if (this.historyOf()?.id === entry.id) {
      this.historyOf.set(null);
      return;
    }
    this.historyOf.set({ id: entry.id, status: 'loading', items: [] });
    this.api.history(this.patientId(), entry.id).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (items) => this.historyOf.set({ id: entry.id, status: 'ready', items: [...items].reverse() }),
      error: () => this.historyOf.set({ id: entry.id, status: 'error', items: [] }),
    });
  }
}
