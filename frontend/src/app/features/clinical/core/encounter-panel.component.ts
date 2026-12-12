import { ChangeDetectionStrategy, Component, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { AbstractControl, FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Observable, forkJoin, of } from 'rxjs';
import { catchError } from 'rxjs/operators';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { formatDateTime } from '../../../shared/util/format';
import { ClinicalRecordApi } from '../clinical-record.api';
import { EncounterDetail, LinkableItem, PlanDetailRef } from '../clinical-record.models';
import { clinicalError, textOrUndefined } from './clinical-errors';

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

/**
 * Encounter detail. An OPEN encounter of the current author is the "Atención en curso" work panel
 * (notes, exam by blocks, procedures, close with confirmation); a CLOSED one is read-only and only
 * accepts addenda from users who can close.
 */
@Component({
  selector: 'sn-encounter-panel',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent],
  templateUrl: './encounter-panel.component.html',
  styleUrl: './encounter-panel.component.scss',
})
export class EncounterPanelComponent implements OnInit {
  private readonly api = inject(ClinicalRecordApi);
  private readonly fb = inject(FormBuilder);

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
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly detail = signal<EncounterDetail | null>(null);
  protected readonly actionError = signal<string | null>(null);
  protected readonly savedMessage = signal<string | null>(null);
  protected readonly busy = signal(false);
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
    completesItem: [false],
  });
  protected readonly addendumForm = this.fb.nonNullable.group({
    reason: ['', [Validators.required, Validators.minLength(5), Validators.maxLength(300)]],
    content: ['', [Validators.required, Validators.maxLength(4000)]],
  });

  ngOnInit(): void {
    this.load(false);
  }

  protected load(silent: boolean): void {
    if (!silent) {
      this.status.set('loading');
    }
    this.api.encounter(this.patientId(), this.encounterId()).subscribe({
      next: (d) => {
        this.detail.set(d);
        this.notesForm.reset({
          reason: d.reason,
          proceduresSummary: d.proceduresSummary ?? '',
          findings: d.findings ?? '',
          indications: d.indications ?? '',
          followUpPlan: d.followUpPlan ?? '',
        });
        this.examForm.reset({
          extraoral: d.exam?.extraoral ?? '',
          intraoral: d.exam?.intraoral ?? '',
          tmj: d.exam?.tmj ?? '',
          softTissue: d.exam?.softTissue ?? '',
          periodontium: d.exam?.periodontium ?? '',
          observations: d.exam?.observations ?? '',
        });
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(clinicalError(e, 'No se pudo cargar la atención.'));
        this.status.set('error');
      },
    });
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
        version: d.version,
      }),
      'Notas guardadas.',
      'No se pudieron guardar las notas.',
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
      }),
      'Examen guardado.',
      'No se pudo guardar el examen.',
    );
  }

  /** Runs a write, then reloads the encounter silently so version and lists stay in sync. */
  private run(request: Observable<unknown>, okMessage: string, failMessage: string): void {
    this.busy.set(true);
    this.actionError.set(null);
    this.savedMessage.set(null);
    request.subscribe({
      next: () => {
        this.busy.set(false);
        this.savedMessage.set(okMessage);
        this.load(true);
        this.changed.emit();
      },
      error: (e) => {
        this.busy.set(false);
        this.actionError.set(clinicalError(e, failMessage));
      },
    });
  }

  protected openProcedure(): void {
    this.procedureForm.reset({ description: '', toothCode: '', surface: '', notes: '', treatmentItemId: '', completesItem: false });
    this.sheetError.set(null);
    this.procedureOpen.set(true);
    this.loadLinkable();
  }

  private loadLinkable(): void {
    this.linkableState.set('loading');
    this.api.plans(this.patientId()).subscribe({
      next: (plans) => {
        const open = plans.filter((p) => p.status !== 'CANCELADO' && p.status !== 'COMPLETADO');
        if (open.length === 0) {
          this.linkable.set([]);
          this.linkableState.set('ready');
          return;
        }
        forkJoin(open.map((p) => this.api.plan(this.patientId(), p.id).pipe(catchError(() => of(null))))).subscribe((details) => {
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
      })
      .subscribe({
        next: () => {
          this.busy.set(false);
          this.procedureOpen.set(false);
          this.savedMessage.set('Procedimiento registrado.');
          this.load(true);
          this.changed.emit();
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
    this.api.closeEncounter(this.patientId(), d.id, d.version).subscribe({
      next: () => {
        this.busy.set(false);
        this.closeOpen.set(false);
        this.savedMessage.set('Atención cerrada.');
        this.load(true);
        this.changed.emit();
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
      .subscribe({
        next: () => {
          this.busy.set(false);
          this.addendumOpen.set(false);
          this.savedMessage.set('Adenda registrada.');
          this.load(true);
          this.changed.emit();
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
