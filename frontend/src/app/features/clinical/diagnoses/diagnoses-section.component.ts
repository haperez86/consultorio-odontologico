import { ChangeDetectionStrategy, Component, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ClinicTimezone } from '../../agenda/clinic-timezone.service';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { formatDateTime } from '../../../shared/util/format';
import { ALL_TEETH } from '../odontogram/odontogram.models';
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

/** Diagnoses written by the professional (RF-026): never generated; every change is a new entry. */
@Component({
  selector: 'sn-diagnoses-section',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent],
  templateUrl: './diagnoses-section.component.html',
  styleUrl: './diagnoses-section.component.scss',
})
export class DiagnosesSectionComponent {
  private readonly api = inject(DiagnosesApi);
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

  constructor() {
    effect(() => {
      this.patientId();
      this.filter();
      untracked(() => this.load());
    });
  }

  protected load(): void {
    this.status.set('loading');
    this.api.list(this.patientId(), this.filter()).subscribe({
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
    this.form.reset({ description: '', toothCode: '', status: 'ACTIVE' });
    this.formError.set(null);
    this.mode.set({ kind: 'create' });
  }

  protected openRevise(entry: DiagnosisEntry): void {
    this.form.reset({ description: entry.description, toothCode: '', status: entry.status });
    this.formError.set(null);
    this.mode.set({ kind: 'revise', entry });
  }

  protected closeForm(): void {
    this.mode.set(null);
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
    request.subscribe({
      next: () => this.afterWrite(mode.kind === 'create' ? 'Diagnóstico registrado.' : 'Diagnóstico actualizado.'),
      error: (error) => {
        this.saving.set(false);
        this.formError.set(writeErrorMessage(error, 'No se pudo guardar el diagnóstico. Inténtalo de nuevo.'));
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
    this.api.revise(this.patientId(), entry.id, { encounterId, status: 'RESOLVED' }).subscribe({
      next: () => this.afterWrite('Diagnóstico marcado como resuelto.'),
      error: (error) => {
        this.saving.set(false);
        this.actionError.set(writeErrorMessage(error, 'No se pudo actualizar el diagnóstico.'));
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
    this.api.history(this.patientId(), entry.id).subscribe({
      next: (items) => this.historyOf.set({ id: entry.id, status: 'ready', items: [...items].reverse() }),
      error: () => this.historyOf.set({ id: entry.id, status: 'error', items: [] }),
    });
  }
}
