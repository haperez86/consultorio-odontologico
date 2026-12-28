import { ChangeDetectionStrategy, Component, DestroyRef, ElementRef, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { whileOpen } from '../../../core/navigation/while-open';
import { AbstractControl, FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Observable, forkJoin, of } from 'rxjs';
import { catchError, tap } from 'rxjs/operators';
import { UnsavedChanges } from '../../../core/navigation/unsaved-changes.service';
import { IconComponent } from '../../../shared/ui/icon.component';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { UnsavedChangesComponent } from '../../../shared/ui/unsaved-changes.component';
import { formatDateTime } from '../../../shared/util/format';
import { ClinicalRecordApi } from '../clinical-record.api';
import { EncounterDetail, LinkableItem, PlanDetailRef } from '../clinical-record.models';
import { clinicalError, textOrUndefined } from './clinical-errors';
import { ConsentNoticeComponent } from './consent-notice.component';
import { sameValues } from './form-changes';

export const SURFACES = [
  { code: 'M', label: 'M · Mesial' },
  { code: 'D', label: 'D · Distal' },
  { code: 'V', label: 'V · Vestibular' },
  { code: 'L', label: 'L · Lingual o palatina' },
  { code: 'O', label: 'O · Oclusal o incisal' },
];

const EXAM_FIELDS = [
  { key: 'extraoral', label: 'Extraoral' },
  { key: 'intraoral', label: 'Intraoral' },
  { key: 'tmj', label: 'Articulación temporomandibular (ATM)' },
  { key: 'softTissue', label: 'Tejidos blandos' },
  { key: 'periodontium', label: 'Periodonto' },
  { key: 'observations', label: 'Observaciones' },
] as const;

type Texts = Record<string, string>;

/**
 * Encounter detail. An OPEN encounter of the current author is the "Atención en curso" work panel
 * (notes, exam by blocks, procedures, close with confirmation); a CLOSED one is read-only and only
 * accepts addenda from users who can close.
 */
@Component({
  selector: 'sn-encounter-panel',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ConsentNoticeComponent, IconComponent, ReactiveFormsModule, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent, UnsavedChangesComponent],
  templateUrl: './encounter-panel.component.html',
  styleUrl: './encounter-panel.component.scss',
})
export class EncounterPanelComponent implements OnInit {
  private readonly api = inject(ClinicalRecordApi);
  private readonly fb = inject(FormBuilder);
  private readonly unsaved = inject(UnsavedChanges);
  private readonly destroyRef = inject(DestroyRef);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  readonly patientId = input.required<string>();
  readonly encounterId = input.required<string>();
  readonly canWrite = input(false);
  readonly canClose = input(false);
  readonly userId = input<number | string | null>(null);
  readonly changed = output<void>();
  readonly back = output<void>();

  protected readonly formatDateTime = formatDateTime;
  protected readonly surfaces = SURFACES;
  protected readonly examFields = EXAM_FIELDS;
  /** `missing`: the requested encounter is not in this patient's record (old link, or someone else's). */
  protected readonly status = signal<'loading' | 'ready' | 'error' | 'missing'>('loading');
  protected readonly loadError = signal('');
  protected readonly detail = signal<EncounterDetail | null>(null);
  protected readonly actionError = signal<string | null>(null);
  protected readonly savedMessage = signal<string | null>(null);
  protected readonly busy = signal(false);
  /** Block being saved, to say so on its own button. */
  protected readonly savingBlock = signal<'notes' | 'exam' | null>(null);
  protected readonly procedureOpen = signal(false);
  protected readonly closeOpen = signal(false);
  protected readonly addendumOpen = signal(false);
  protected readonly sheetError = signal<string | null>(null);
  protected readonly linkable = signal<LinkableItem[]>([]);
  protected readonly linkableState = signal<'idle' | 'loading' | 'ready' | 'error'>('idle');

  protected readonly isOpen = computed(() => this.detail()?.status === 'OPEN');
  protected readonly isAuthor = computed(() => {
    const d = this.detail();
    return !!d && this.userId() !== null && String(d.professional.id) === String(this.userId());
  });
  /** Editing is only offered on an OPEN encounter of its author with clinical:write. */
  protected readonly editable = computed(() => this.isOpen() && this.canWrite() && this.isAuthor());

  protected readonly notesForm = this.fb.nonNullable.group({
    reason: ['', [Validators.required, Validators.maxLength(500)]],
    proceduresSummary: ['', Validators.maxLength(4000)],
    findings: ['', Validators.maxLength(4000)],
    indications: ['', Validators.maxLength(4000)],
    followUpPlan: ['', Validators.maxLength(4000)],
    assessment: ['', Validators.maxLength(4000)],
    prognosis: ['', Validators.maxLength(4000)],
    supplies: ['', Validators.maxLength(4000)],
    incidents: ['', Validators.maxLength(4000)],
    patientResponse: ['', Validators.maxLength(4000)],
  });
  protected readonly examForm = this.fb.nonNullable.group({
    extraoral: ['', Validators.maxLength(4000)],
    intraoral: ['', Validators.maxLength(4000)],
    tmj: ['', Validators.maxLength(4000)],
    softTissue: ['', Validators.maxLength(4000)],
    periodontium: ['', Validators.maxLength(4000)],
    observations: ['', Validators.maxLength(4000)],
  });
  protected readonly procedureForm = this.fb.nonNullable.group({
    description: ['', [Validators.required, Validators.maxLength(300)]],
    toothCode: ['', Validators.maxLength(3)],
    surface: [''],
    notes: ['', Validators.maxLength(1000)],
    treatmentItemId: [''],
    anatomicalArea: ['', Validators.maxLength(100)],
    completesItem: [false],
  });
  protected readonly addendumForm = this.fb.nonNullable.group({
    reason: ['', [Validators.required, Validators.minLength(5), Validators.maxLength(300)]],
    content: ['', [Validators.required, Validators.maxLength(4000)]],
  });

  /** Last saved texts. `version` is the one those notes were read with. */
  private savedNotes: { texts: Texts; version: number } | null = null;
  private savedExam: Texts | null = null;
  private readonly closingSheet = signal(false);

  ngOnInit(): void {
    this.load(false);
  }

  // ---- unsaved changes ----
  protected notesChanged(): boolean {
    return this.editable() && !!this.savedNotes && !sameValues(this.notesForm.getRawValue(), this.savedNotes.texts);
  }

  protected examChanged(): boolean {
    return this.editable() && !!this.savedExam && !sameValues(this.examForm.getRawValue(), this.savedExam);
  }

  private procedureChanged(): boolean {
    return this.procedureOpen() && Object.values(this.procedureForm.getRawValue()).some((v) => (typeof v === 'string' ? v.trim() !== '' : v));
  }

  private addendumChanged(): boolean {
    return this.addendumOpen() && Object.values(this.addendumForm.getRawValue()).some((v) => v.trim() !== '');
  }

  protected readonly hasChanges = () =>
    this.busy() || this.notesChanged() || this.examChanged() || this.procedureChanged() || this.addendumChanged();

  protected leaveMessage(): string {
    const all = !this.closingSheet();
    const lost = [
      all && this.notesChanged() ? 'las notas' : '',
      all && this.examChanged() ? 'el examen' : '',
      this.procedureChanged() ? 'el procedimiento' : '',
      this.addendumChanged() ? 'la adenda' : '',
    ].filter(Boolean);
    return `Hay cambios sin guardar en ${new Intl.ListFormat('es').format(lost)}. Si sales, se perderán.`;
  }

  protected goBack(): void {
    this.unsaved.whenCanLeave(() => this.back.emit());
  }

  /** Closing a sheet only loses what was typed in it: pending notes stay in the panel. */
  protected async closeSheet(sheet: 'procedure' | 'addendum' | 'close'): Promise<void> {
    if (this.busy() || this.procedureChanged() || this.addendumChanged()) {
      this.closingSheet.set(true);
      const leave = await this.unsaved.canLeave();
      this.closingSheet.set(false);
      if (!leave) {
        return;
      }
    }
    ({ procedure: this.procedureOpen, addendum: this.addendumOpen, close: this.closeOpen })[sheet].set(false);
  }

  protected load(silent: boolean): void {
    if (!silent) {
      this.status.set('loading');
    }
    this.api.encounter(this.patientId(), this.encounterId()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (d) => {
        if (d.id !== this.encounterId()) {
          this.status.set('missing');
          return;
        }
        this.detail.set(d);
        this.syncForms(d);
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(clinicalError(e, 'No se pudo cargar la atención.'));
        this.status.set([400, 404].includes(e?.status) ? 'missing' : 'error');
      },
    });
  }

  /** Refreshes each form, except the one with unsaved text: saving one block must not erase what was typed in the other. */
  private syncForms(d: EncounterDetail): void {
    const notes = {
      reason: d.reason,
      proceduresSummary: d.proceduresSummary ?? '',
      findings: d.findings ?? '',
      indications: d.indications ?? '',
      followUpPlan: d.followUpPlan ?? '',
      assessment: d.assessment ?? '',
      prognosis: d.prognosis ?? '',
      supplies: d.supplies ?? '',
      incidents: d.incidents ?? '',
      patientResponse: d.patientResponse ?? '',
    };
    if (!this.savedNotes || !this.notesChanged()) {
      this.notesForm.reset(notes);
      this.savedNotes = { texts: notes, version: d.version };
    } else if (sameValues(notes, this.savedNotes.texts)) {
      this.savedNotes.version = d.version;
    }
    // Otherwise the notes also changed elsewhere: the old version is kept so the server refuses to overwrite them (409).
    const exam = {
      extraoral: d.exam?.extraoral ?? '',
      intraoral: d.exam?.intraoral ?? '',
      tmj: d.exam?.tmj ?? '',
      softTissue: d.exam?.softTissue ?? '',
      periodontium: d.exam?.periodontium ?? '',
      observations: d.exam?.observations ?? '',
    };
    if (!this.savedExam || !this.examChanged()) {
      this.examForm.reset(exam);
      this.savedExam = exam;
    }
  }

  protected saveNotes(): void {
    const d = this.detail();
    if (!d || this.busy()) {
      return;
    }
    if (this.notesForm.invalid) {
      this.notesForm.markAllAsTouched();
      return;
    }
    const v = this.notesForm.getRawValue();
    this.run(
      this.api.updateEncounter(this.patientId(), d.id, {
        reason: v.reason.trim(),
        proceduresSummary: textOrUndefined(v.proceduresSummary),
        findings: textOrUndefined(v.findings),
        indications: textOrUndefined(v.indications),
        followUpPlan: textOrUndefined(v.followUpPlan),
        assessment: textOrUndefined(v.assessment),
        prognosis: textOrUndefined(v.prognosis),
        supplies: textOrUndefined(v.supplies),
        incidents: textOrUndefined(v.incidents),
        patientResponse: textOrUndefined(v.patientResponse),
        version: this.savedNotes?.version ?? d.version,
      }).pipe(tap(() => (this.savedNotes = { texts: v, version: this.savedNotes?.version ?? d.version }))),
      'Notas guardadas.',
      'No se pudieron guardar las notas.',
      'notes',
    );
  }

  protected saveExam(): void {
    const d = this.detail();
    if (!d || this.busy()) {
      return;
    }
    if (this.examForm.invalid) {
      this.examForm.markAllAsTouched();
      return;
    }
    const v = this.examForm.getRawValue();
    this.run(
      this.api.saveExam(this.patientId(), d.id, {
        extraoral: textOrUndefined(v.extraoral),
        intraoral: textOrUndefined(v.intraoral),
        tmj: textOrUndefined(v.tmj),
        softTissue: textOrUndefined(v.softTissue),
        periodontium: textOrUndefined(v.periodontium),
        observations: textOrUndefined(v.observations),
      }).pipe(tap(() => (this.savedExam = v))),
      'Examen guardado.',
      'No se pudo guardar el examen.',
      'exam',
    );
  }

  /** Runs a write, then reloads the encounter silently so version and lists stay in sync. */
  private run(request: Observable<unknown>, okMessage: string, failMessage: string, block: 'notes' | 'exam'): void {
    this.busy.set(true);
    this.savingBlock.set(block);
    this.actionError.set(null);
    this.savedMessage.set(null);
    request.pipe(whileOpen(this.destroyRef)).subscribe({
      next: () => {
        this.busy.set(false);
        this.savingBlock.set(null);
        this.savedMessage.set(okMessage);
        this.afterWrite();
      },
      error: (e) => {
        this.busy.set(false);
        this.savingBlock.set(null);
        this.actionError.set(clinicalError(e, failMessage));
        this.revealActionError();
      },
    });
  }

  private afterWrite(): void {
    if (this.destroyRef.destroyed) {
      return; // The user left while it was being saved.
    }
    this.load(true);
    this.changed.emit();
  }

  /** The alert is at the top of a long panel and the button at the bottom: a refusal must not go unnoticed. */
  private revealActionError(): void {
    setTimeout(() => this.host.nativeElement.querySelector('.panel > .sn-alert')?.scrollIntoView?.({ block: 'center' }));
  }

  protected openProcedure(): void {
    this.procedureForm.reset({ description: '', toothCode: '', surface: '', notes: '', treatmentItemId: '', completesItem: false, anatomicalArea: '' });
    this.sheetError.set(null);
    this.procedureOpen.set(true);
    this.loadLinkable();
  }

  private loadLinkable(): void {
    this.linkableState.set('loading');
    this.api.plans(this.patientId()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (plans) => {
        const open = plans.filter((p) => p.status !== 'CANCELADO' && p.status !== 'COMPLETADO');
        if (open.length === 0) {
          this.linkable.set([]);
          this.linkableState.set('ready');
          return;
        }
        forkJoin(open.map((p) => this.api.plan(this.patientId(), p.id).pipe(catchError(() => of(null))))).pipe(takeUntilDestroyed(this.destroyRef)).subscribe((details) => {
          const items: LinkableItem[] = [];
          for (const plan of details.filter((p): p is PlanDetailRef => p !== null)) {
            for (const item of plan.items) {
              if (item.status === 'PENDIENTE' || item.status === 'EN_CURSO') {
                items.push({ id: item.id, label: `${plan.title} · ${item.seq}. ${item.description}` });
              }
            }
          }
          this.linkable.set(items);
          this.linkableState.set('ready');
        });
      },
      error: () => this.linkableState.set('error'),
    });
  }

  protected addProcedure(): void {
    const d = this.detail();
    if (!d || this.busy()) {
      return;
    }
    if (this.procedureForm.invalid) {
      this.procedureForm.markAllAsTouched();
      return;
    }
    const v = this.procedureForm.getRawValue();
    const itemId = textOrUndefined(v.treatmentItemId);
    this.busy.set(true);
    this.sheetError.set(null);
    this.api
      .addProcedure(this.patientId(), d.id, {
        description: v.description.trim(),
        toothCode: textOrUndefined(v.toothCode),
        surface: textOrUndefined(v.surface),
        notes: textOrUndefined(v.notes),
        treatmentItemId: itemId,
        completesItem: itemId ? v.completesItem : undefined,
        anatomicalArea: textOrUndefined(v.anatomicalArea),
      })
      .pipe(whileOpen(this.destroyRef))
      .subscribe({
        next: () => {
          this.busy.set(false);
          this.procedureOpen.set(false);
          this.savedMessage.set('Procedimiento registrado.');
          this.afterWrite();
        },
        error: (e) => {
          this.busy.set(false);
          this.sheetError.set(clinicalError(e, 'No se pudo registrar el procedimiento.'));
        },
      });
  }

  protected openClose(): void {
    this.sheetError.set(null);
    this.closeOpen.set(true);
  }

  protected confirmClose(): void {
    const d = this.detail();
    if (!d || this.busy()) {
      return;
    }
    this.busy.set(true);
    this.sheetError.set(null);
    this.api.closeEncounter(this.patientId(), d.id, d.version).pipe(whileOpen(this.destroyRef)).subscribe({
      next: () => {
        this.busy.set(false);
        this.closeOpen.set(false);
        this.savedMessage.set('Atención cerrada.');
        this.afterWrite();
      },
      error: (e) => {
        this.busy.set(false);
        this.sheetError.set(clinicalError(e, 'No se pudo cerrar la atención.'));
      },
    });
  }

  protected openAddendum(): void {
    this.addendumForm.reset({ reason: '', content: '' });
    this.sheetError.set(null);
    this.addendumOpen.set(true);
  }

  protected saveAddendum(): void {
    const d = this.detail();
    if (!d || this.busy()) {
      return;
    }
    if (this.addendumForm.invalid) {
      this.addendumForm.markAllAsTouched();
      return;
    }
    const v = this.addendumForm.getRawValue();
    this.busy.set(true);
    this.sheetError.set(null);
    this.api
      .createAddendum(this.patientId(), { targetType: 'ENCOUNTER', targetId: d.id, reason: v.reason.trim(), content: v.content.trim() })
      .pipe(whileOpen(this.destroyRef))
      .subscribe({
        next: () => {
          this.busy.set(false);
          this.addendumOpen.set(false);
          this.savedMessage.set('Adenda registrada.');
          this.afterWrite();
        },
        error: (e) => {
          this.busy.set(false);
          this.sheetError.set(clinicalError(e, 'No se pudo registrar la adenda.'));
        },
      });
  }

  protected invalid(control: AbstractControl): boolean {
    return control.touched && control.invalid;
  }
}
