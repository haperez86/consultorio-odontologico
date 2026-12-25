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
  WritableSignal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { UnsavedChanges } from '../../../core/navigation/unsaved-changes.service';
import { NgTemplateOutlet } from '@angular/common';
import { FormBuilder, FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { Subscription } from 'rxjs';
import { ClinicTimezone } from '../../agenda/clinic-timezone.service';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { UnsavedChangesComponent } from '../../../shared/ui/unsaved-changes.component';
import { isUncertain, writeFailure } from '../core/clinical-errors';
import { ClinicalWrite, ClinicalWrites, WriteNotice } from '../core/clinical-writes.service';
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
  isCompleteOdontogram,
  surfaceLabel,
} from './odontogram.models';
import { ToothDetailComponent } from './tooth-detail.component';

type LoadStatus = 'loading' | 'ready' | 'error';

/**
 * Finding form of ONE tooth of ONE patient. Text, progress and messages live here, so a late answer can only reach the
 * tooth it was sent for.
 */
interface ToothForm {
  readonly patientId: string;
  readonly toothCode: number;
  readonly group: FormGroup<{ conditionCode: FormControl<string>; notes: FormControl<string> }>;
  /** What the last write was sent for. */
  readonly target: WritableSignal<ToothSelection>;
  readonly saving: WritableSignal<boolean>;
  readonly error: WritableSignal<string | null>;
  /** The error is an unknown result, not a refusal. */
  readonly uncertain: WritableSignal<boolean>;
  readonly saved: WritableSignal<string | null>;
}

/** Tooth and surface a finding was sent for, and what the form said. */
interface FindingContext {
  target: ToothSelection;
  values: { conditionCode: string; notes: string };
}

/** Looking at teeth and surfaces is not an edit; a condition or a note is. */
function hasText(form: ToothForm): boolean {
  const { conditionCode, notes } = form.group.getRawValue();
  return conditionCode !== '' || notes.trim() !== '';
}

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
    UnsavedChangesComponent,
  ],
  templateUrl: './odontogram-section.component.html',
  styleUrl: './odontogram-section.component.scss',
})
export class OdontogramSectionComponent {
  private readonly destroyRef = inject(DestroyRef);
  private readonly api = inject(OdontogramApi);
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

  /** Reads in progress: a new one cancels the previous one, so a late answer never replaces the current data. */
  private chartRead?: Subscription;
  private historyRead?: Subscription;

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
  /** The refresh after a write failed: the chart on screen may miss the latest finding. */
  protected readonly stale = signal(false);
  /** One form per tooth of the current patient, in memory only. */
  private readonly toothForms = signal<ReadonlyMap<number, ToothForm>>(new Map());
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

  /** Form of the selected tooth: changing the tooth changes the whole form, not just its number. */
  protected readonly toothForm = computed(() => {
    const sel = this.selection();
    return sel ? (this.toothForms().get(sel.code) ?? null) : null;
  });
  /** Findings that could not be saved, of teeth that are no longer on screen. */
  protected readonly failedElsewhere = computed(() => {
    const current = this.toothForm();
    return [...this.toothForms().values()].filter((f) => f !== current && f.error()).map((f) => ({ ...f.target(), uncertain: f.uncertain() }));
  });

  private readonly forms = computed(() => [...this.toothForms().values()]);
  /** The question is about leaving one tooth, not the section: findings already sent stay under watch here. */
  private readonly leavingTooth = signal(false);
  protected readonly sending = computed(() => !this.leavingTooth() && this.forms().some((f) => f.saving()));
  protected readonly hasChanges = () => this.forms().some((f) => f.saving() || hasText(f));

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
        this.toothForms.set(new Map());
        this.historyRead?.unsubscribe();
        this.loadCatalog();
        this.loadOdontogram();
      });
    });
    effect(() => {
      const notice = this.writes.takeResume('finding', this.patientId());
      if (notice) {
        untracked(() => this.restore(notice));
      }
    });
    this.writes.settledLate(this.patientId).subscribe(({ write, state }) => {
      if (write.form === 'finding') {
        this.refreshAfter(write.context as FindingContext, state === 'saved');
      }
    });
  }

  /** Back from a notice: the original tooth and surface, with what was typed and the reason it was not saved. */
  private restore(notice: WriteNotice): void {
    const { target, values } = notice.write.context as FindingContext;
    this.leaveTooth(() => {
      this.writes.dismiss(notice);
      const dentition: Dentition = target.code > 50 ? 'TEMPORARY' : 'ADULT';
      if (dentition !== this.dentition()) {
        this.dentition.set(dentition);
        this.loadOdontogram();
      }
      this.clearSelection();
      this.select(target);
      const form = this.toothForm()!;
      form.group.setValue(values);
      this.showFailure(form, target, notice.state === 'uncertain', notice.reason);
    });
  }

  private showFailure(form: ToothForm, sent: ToothSelection, uncertain: boolean, refusal: string): void {
    const text = uncertain ? writeFailure(null, '') : refusal;
    const now = this.selection();
    const same = now?.code === sent.code && now.surface === sent.surface;
    form.target.set(sent);
    form.uncertain.set(uncertain);
    form.error.set(same ? text : `${uncertain ? 'Sin confirmar: hallazgo' : 'No se registró el hallazgo'} de la ${this.targetLabel(sent)}. ${text}`);
  }

  /** A finding confirmed after its form was left, or given up as unconfirmed: it must not stay there ready to be sent again. */
  private refreshAfter({ target, values }: FindingContext, saved: boolean): void {
    const form = this.toothForms().get(target.code);
    if (saved && form && !form.saving()) {
      const now = form.group.getRawValue();
      if (now.conditionCode === values.conditionCode && now.notes === values.notes) {
        form.group.reset({ conditionCode: '', notes: '' });
        form.error.set(null);
      }
    }
    this.loadOdontogram(true);
    if (this.selection()?.code === target.code) {
      this.loadHistory(target.code);
    }
  }

  protected loadCatalog(): void {
    this.api.conditions().subscribe({
      next: (list) => this.conditions.set(list),
      error: () => this.conditions.set([]),
    });
  }

  /** `quiet` refreshes without hiding the chart; if it fails, what was already confirmed stays on screen. */
  protected loadOdontogram(quiet = false): void {
    const dentition = this.dentition();
    this.chartRead?.unsubscribe();
    if (!quiet) {
      this.status.set('loading');
      this.data.set(null);
      this.stale.set(false);
    }
    const failed = () => (this.data() ? this.stale.set(true) : this.status.set('error'));
    this.chartRead = this.api.odontogram(this.patientId(), dentition).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (res) => {
        if (!isCompleteOdontogram(res, dentition)) {
          failed();
          return;
        }
        this.data.set(res);
        this.stale.set(false);
        this.status.set('ready');
      },
      error: failed,
    });
  }

  protected setDentition(d: Dentition): void {
    if (d === this.dentition()) {
      return;
    }
    this.leaveTooth(() => {
      this.dentition.set(d);
      this.clearSelection();
      this.loadOdontogram();
    });
  }

  protected onSelect(sel: ToothSelection): void {
    if (sel.code === this.selection()?.code) {
      this.select(sel);
    } else {
      this.leaveTooth(() => this.select(sel));
    }
  }

  /**
   * Text that was not sent is only dropped if the user says so. A finding already sent does not hold the user back: its
   * form stays in memory and its result is reported with the name of its own tooth.
   */
  private leaveTooth(action: () => void): void {
    const form = this.toothForm();
    if (!form || form.saving() || !hasText(form)) {
      action();
      return;
    }
    this.leavingTooth.set(true);
    const leave = this.unsaved.canLeave();
    if (leave === true) {
      this.leavingTooth.set(false);
      action();
      return;
    }
    void leave.then((discard) => {
      this.leavingTooth.set(false);
      if (discard) {
        form.group.reset({ conditionCode: '', notes: '' });
        action();
      }
    });
  }

  protected leaveMessage(): string {
    const current = this.toothForm();
    const teeth = this.leavingTooth() && current ? [current] : this.forms().filter(hasText);
    const names = new Intl.ListFormat('es').format(teeth.map((f) => String(f.toothCode)));
    return `Hay un hallazgo sin guardar en ${teeth.length > 1 ? 'las piezas' : 'la pieza'} ${names}. Si sales, se perderá lo que escribiste.`;
  }

  private select(sel: ToothSelection): void {
    const previous = this.selection();
    this.clearMessages();
    this.ensureToothForm(sel);
    this.selection.set(sel);
    this.resetCondition();
    if (previous?.code !== sel.code) {
      this.loadHistory(sel.code);
    }
  }

  protected selectSurface(surface: Surface | null): void {
    const sel = this.selection();
    if (sel) {
      this.select({ code: sel.code, surface });
    }
  }

  protected onSurfaceSelectValue(value: string): void {
    this.selectSurface(value === '' ? null : (value as Surface));
  }

  protected closePanel(): void {
    this.leaveTooth(() => this.clearSelection());
  }

  private clearSelection(): void {
    this.clearMessages();
    this.selection.set(null);
  }

  /** The messages of the tooth on screen have been seen once the selection changes. */
  private clearMessages(): void {
    const current = this.toothForm();
    current?.error.set(null);
    current?.saved.set(null);
  }

  private ensureToothForm(sel: ToothSelection): void {
    if (this.toothForms().has(sel.code)) {
      return;
    }
    const created: ToothForm = {
      patientId: this.patientId(),
      toothCode: sel.code,
      group: this.fb.group({
        conditionCode: ['', Validators.required],
        notes: ['', Validators.maxLength(500)],
      }),
      target: signal(sel),
      saving: signal(false),
      error: signal(null),
      uncertain: signal(false),
      saved: signal(null),
    };
    this.toothForms.update((forms) => new Map(forms).set(sel.code, created));
  }

  private resetCondition(): void {
    const control = this.toothForm()?.group.controls.conditionCode;
    if (control?.value && !this.options().some((c) => c.code === control.value)) {
      control.setValue('');
    }
  }

  private loadHistory(code: number): void {
    this.historyRead?.unsubscribe();
    this.history.set({ status: 'loading', items: [] });
    this.historyRead = this.api.history(this.patientId(), code).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (items) => this.history.set({ status: 'ready', items }),
      error: () => this.history.set({ status: 'error', items: [] }),
    });
  }

  protected submit(): void {
    const sel = this.selection();
    const encounterId = this.openEncounterId();
    const form = this.toothForm();
    if (!sel || !encounterId || !form || !this.canWrite() || form.group.invalid || form.saving()) {
      form?.group.markAllAsTouched();
      return;
    }
    // Never send a form that was filled in for another tooth or patient.
    if (form.toothCode !== sel.code || form.patientId !== this.patientId()) {
      return;
    }
    const sent = form.group.getRawValue();
    form.target.set(sel);
    form.saving.set(true);
    form.error.set(null);
    form.saved.set(null);
    const write: ClinicalWrite<FindingContext> = {
      patientId: form.patientId, section: 'odontograma', form: 'finding', what: `hallazgo de la ${this.targetLabel(sel)}`,
      context: { target: sel, values: sent },
    };
    this.api
      .createFinding(form.patientId, {
        encounterId,
        toothCode: sel.code,
        ...(sel.surface ? { surface: sel.surface } : {}),
        conditionCode: sent.conditionCode,
        ...(sent.notes.trim() ? { notes: sent.notes.trim() } : {}),
      })
      .pipe(this.writes.track(write, this.destroyRef))
      .subscribe({
        next: () => {
          form.saving.set(false);
          const now = form.group.getRawValue();
          if (now.conditionCode === sent.conditionCode && now.notes === sent.notes) {
            form.group.reset({ conditionCode: '', notes: '' });
          }
          if (form.patientId !== this.patientId()) {
            return;
          }
          if (this.toothForm() === form) {
            form.saved.set(`Hallazgo registrado. Corresponde a la ${this.targetLabel(sel)}.`);
            this.loadHistory(sel.code);
          }
          this.loadOdontogram(true);
          this.changed.emit();
        },
        error: (error) => {
          form.saving.set(false);
          if (form.patientId !== this.patientId()) {
            this.writes.report(write, error);
            return;
          }
          const uncertain = isUncertain(error);
          this.showFailure(form, sel, uncertain, writeErrorMessage(error, 'No se pudo registrar el hallazgo. Revisa los datos e inténtalo de nuevo.'));
          if (uncertain) {
            // Reads only: lets the user see whether the finding is already there.
            this.loadOdontogram(true);
            if (this.toothForm() === form) {
              this.loadHistory(sel.code);
            }
          }
        },
      });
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

  protected targetLabel(sel: ToothSelection): string {
    return `pieza ${sel.code}, ${sel.surface ? surfaceLabel(sel.surface) : 'pieza completa'}`;
  }

  protected toothTitle(code: number): string {
    return `Pieza ${code}`;
  }
}
