import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ClinicTimezone } from '../../agenda/clinic-timezone.service';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { writeErrorMessage } from '../diagnoses/clinical-errors';
import { formatDateTime } from '../../../shared/util/format';
import { OdontogramApi } from './odontogram.api';
import { OdontogramComponent } from './odontogram.component';
import {
  DENTITION_LABELS,
  Dentition,
  OdontogramResponse,
  SURFACES,
  Surface,
  ToothCondition,
  ToothFindingEntry,
  ToothSelection,
  ToothState,
  applicableConditions,
  conditionVisual,
  surfaceLabel,
} from './odontogram.models';
import { ToothDetailComponent } from './tooth-detail.component';

type LoadStatus = 'loading' | 'ready' | 'error';

/** Odontogram section of the clinical record: arches, legend, tooth panel, findings form and tooth history. */
@Component({
  selector: 'sn-odontogram-section',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    NgTemplateOutlet,
    ReactiveFormsModule,
    OdontogramComponent,
    ToothDetailComponent,
    SheetComponent,
    StateMessageComponent,
    StickyActionsComponent,
  ],
  templateUrl: './odontogram-section.component.html',
  styleUrl: './odontogram-section.component.scss',
})
export class OdontogramSectionComponent {
  private readonly api = inject(OdontogramApi);
  private readonly fb = inject(FormBuilder).nonNullable;
  private readonly zone = inject(ClinicTimezone).zone;

  readonly patientId = input.required<string>();
  /** Id of the OPEN encounter being worked on; null = read-only. */
  readonly openEncounterId = input<string | null>(null);
  readonly canWrite = input(false);
  /** Emitted after any successful write so the host can refresh its summary. */
  readonly changed = output<void>();

  protected readonly dentitions: Dentition[] = ['ADULT', 'TEMPORARY'];
  protected readonly dentitionLabels = DENTITION_LABELS;
  protected readonly surfaces = SURFACES;
  protected readonly dentition = signal<Dentition>('ADULT');
  protected readonly status = signal<LoadStatus>('loading');
  protected readonly data = signal<OdontogramResponse | null>(null);
  protected readonly conditions = signal<ToothCondition[] | null>(null);
  protected readonly selection = signal<ToothSelection | null>(null);
  protected readonly history = signal<{ status: LoadStatus; items: ToothFindingEntry[] }>({
    status: 'loading',
    items: [],
  });
  protected readonly saving = signal(false);
  protected readonly saveError = signal<string | null>(null);
  protected readonly saved = signal<string | null>(null);
  protected readonly wide = signal(false);

  protected readonly canRecord = computed(() => this.canWrite() && !!this.openEncounterId());
  protected readonly selectedTooth = computed<ToothState | undefined>(() => {
    const sel = this.selection();
    return sel ? this.data()?.teeth.find((t) => t.code === sel.code) : undefined;
  });
  protected readonly options = computed(() => applicableConditions(this.conditions() ?? [], this.selection()?.surface ?? null));
  protected readonly current = computed(() => {
    const tooth = this.selectedTooth();
    return [
      { key: 'whole', label: surfaceLabel(null), finding: tooth?.whole ?? null },
      ...SURFACES.map((s) => ({ key: s, label: surfaceLabel(s), finding: tooth?.surfaces[s] ?? null })),
    ];
  });
  protected readonly historyDesc = computed(() => [...this.history().items].reverse());

  protected readonly form = this.fb.group({
    conditionCode: ['', Validators.required],
    notes: ['', Validators.maxLength(500)],
  });

  constructor() {
    const media = typeof matchMedia === 'function' ? matchMedia('(min-width: 1024px)') : null;
    if (media) {
      this.wide.set(media.matches);
      const listener = (e: MediaQueryListEvent) => this.wide.set(e.matches);
      media.addEventListener('change', listener);
      inject(DestroyRef).onDestroy(() => media.removeEventListener('change', listener));
    }
    // Reload when the patient changes; the first run also loads the catalog.
    effect(() => {
      this.patientId();
      untracked(() => {
        this.selection.set(null);
        this.loadCatalog();
        this.loadOdontogram();
      });
    });
  }

  protected loadCatalog(): void {
    this.api.conditions().subscribe({
      next: (list) => this.conditions.set(list),
      error: () => this.conditions.set([]),
    });
  }

  protected loadOdontogram(): void {
    this.status.set('loading');
    this.api.odontogram(this.patientId(), this.dentition()).subscribe({
      next: (res) => {
        this.data.set(res);
        this.status.set('ready');
      },
      error: () => this.status.set('error'),
    });
  }

  protected setDentition(d: Dentition): void {
    if (d === this.dentition()) {
      return;
    }
    this.dentition.set(d);
    this.selection.set(null);
    this.loadOdontogram();
  }

  protected onSelect(sel: ToothSelection): void {
    const previous = this.selection();
    this.selection.set(sel);
    this.saveError.set(null);
    this.saved.set(null);
    this.resetCondition();
    if (previous?.code !== sel.code) {
      this.loadHistory(sel.code);
    }
  }

  protected selectSurface(surface: Surface | null): void {
    const sel = this.selection();
    if (sel) {
      this.onSelect({ code: sel.code, surface });
    }
  }

  protected onSurfaceSelectValue(value: string): void {
    this.selectSurface(value === '' ? null : (value as Surface));
  }

  protected closePanel(): void {
    this.selection.set(null);
  }

  private resetCondition(): void {
    const code = this.form.controls.conditionCode.value;
    if (code && !this.options().some((c) => c.code === code)) {
      this.form.controls.conditionCode.setValue('');
    }
  }

  private loadHistory(code: number): void {
    this.history.set({ status: 'loading', items: [] });
    this.api.history(this.patientId(), code).subscribe({
      next: (items) => {
        if (this.selection()?.code === code) {
          this.history.set({ status: 'ready', items });
        }
      },
      error: () => this.history.set({ status: 'error', items: [] }),
    });
  }

  protected submit(): void {
    const sel = this.selection();
    const encounterId = this.openEncounterId();
    if (!sel || !encounterId || !this.canWrite() || this.form.invalid || this.saving()) {
      this.form.markAllAsTouched();
      return;
    }
    const { conditionCode, notes } = this.form.getRawValue();
    this.saving.set(true);
    this.saveError.set(null);
    this.api
      .createFinding(this.patientId(), {
        encounterId,
        toothCode: sel.code,
        ...(sel.surface ? { surface: sel.surface } : {}),
        conditionCode,
        ...(notes.trim() ? { notes: notes.trim() } : {}),
      })
      .subscribe({
        next: () => {
          this.saving.set(false);
          this.saved.set('Hallazgo registrado.');
          this.form.reset({ conditionCode: '', notes: '' });
          this.loadOdontogramQuietly();
          this.loadHistory(sel.code);
          this.changed.emit();
        },
        error: (error) => {
          this.saving.set(false);
          this.saveError.set(writeErrorMessage(error, 'No se pudo registrar el hallazgo. Revisa los datos e inténtalo de nuevo.'));
        },
      });
  }

  private loadOdontogramQuietly(): void {
    this.api.odontogram(this.patientId(), this.dentition()).subscribe({ next: (res) => this.data.set(res) });
  }

  protected readonly surfaceLabel = surfaceLabel;

  protected retryHistory(): void {
    const sel = this.selection();
    if (sel) {
      this.loadHistory(sel.code);
    }
  }

  protected visualLabel(code: string): string {
    return conditionVisual(code).label;
  }

  protected when(iso: string): string {
    return formatDateTime(iso, this.zone());
  }

  protected toothTitle(code: number): string {
    return `Pieza ${code}`;
  }
}
