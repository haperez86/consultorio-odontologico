import { ChangeDetectionStrategy, Component, DestroyRef, computed, effect, inject, input, output, signal, untracked, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { UnsavedChanges } from '../../../core/navigation/unsaved-changes.service';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Observable, Subscription } from 'rxjs';
import { HttpErrorResponse } from '@angular/common/http';
import { ClinicTimezone } from '../../agenda/clinic-timezone.service';
import { SessionService } from '../../../core/auth/session.service';
import { LinkedDocumentsComponent } from '../../documents/patient/linked-documents.component';
import { PlanItemFormComponent } from './plan-item-form.component';
import { IconComponent } from '../../../shared/ui/icon.component';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { UnsavedChangesComponent } from '../../../shared/ui/unsaved-changes.component';
import { formatDateTime } from '../../../shared/util/format';
import { isUncertain, writeFailure } from '../core/clinical-errors';
import { ClinicalWrite, ClinicalWrites, WriteNotice } from '../core/clinical-writes.service';
import { sameValues } from '../core/form-changes';
import { writeErrorMessage } from '../diagnoses/clinical-errors';
import { Surface, surfaceLabel } from '../odontogram/odontogram.models';
import { PlansApi } from './plans.api';
import {
  BadgeTone,
  ITEM_STATUS_LABELS,
  ItemStatus,
  PLAN_STATUS_LABELS,
  PlanDetail,
  PlanItem,
  PlanItemBody,
  PlanStatus,
  PlanSummary,
  STATUS_TONES,
  eventLabel,
  isClosed,
  statusText,
} from './plans.models';

type LoadStatus = 'loading' | 'ready' | 'error';
/** Every form remembers the plan it was opened for; its write goes to that plan and to no other. */
type PlanSheet = { kind: 'create' } | { kind: 'edit'; planId: string } | null;
type ItemAction = { kind: 'add' } | { kind: 'edit'; item: PlanItem };
type ItemSheet = (ItemAction & { planId: string }) | null;
type ConfirmAction = { kind: 'plan' } | { kind: 'reject' } | { kind: 'item'; item: PlanItem };
type Confirm = (ConfirmAction & { planId: string }) | null;
/** Sheet a write was sent from, with what was typed in it. */
type PlanContext =
  | { sheet: NonNullable<PlanSheet>; values: PlanValues }
  | { item: NonNullable<ItemSheet>; body: PlanItemBody }
  | { confirm: NonNullable<Confirm>; reason: string };
type PlanValues = { title: string; objective: string; alternatives: string; risks: string; justification: string };
/** What a write was started for: `planId` null = a new plan. */
interface WriteTarget {
  what: string;
  context: PlanContext;
  planId: string | null;
  planTitle: string;
  isOpen: () => boolean;
  close: () => void;
}

function planIdOf(context: PlanContext): string | null {
  if ('sheet' in context) {
    return context.sheet.kind === 'edit' ? context.sheet.planId : null;
  }
  return 'item' in context ? context.item.planId : context.confirm.planId;
}

/** Treatment plans (RF-027): list, detail with items and event log, and editing while an encounter is open. */
@Component({
  selector: 'sn-plans-section',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [IconComponent, ReactiveFormsModule, RouterLink, LinkedDocumentsComponent, PlanItemFormComponent, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent, UnsavedChangesComponent],
  templateUrl: './plans-section.component.html',
  styleUrl: './plans-section.component.scss',
})
export class PlansSectionComponent {
  private readonly destroyRef = inject(DestroyRef);
  private readonly api = inject(PlansApi);
  private readonly unsaved = inject(UnsavedChanges);
  private readonly writes = inject(ClinicalWrites);
  private readonly session = inject(SessionService);
  private readonly fb = inject(FormBuilder).nonNullable;
  private readonly zone = inject(ClinicTimezone).zone;

  readonly patientId = input.required<string>();
  /** Id of the OPEN encounter being worked on; null = read-only. */
  readonly openEncounterId = input<string | null>(null);
  readonly canWrite = input(false);
  /** Emitted after any successful write so the host can refresh its summary. */
  readonly changed = output<void>();

  /** Reads in progress: a new one cancels the previous one, so a late answer never replaces the current plan or list. */
  private listRead?: Subscription;
  private detailRead?: Subscription;

  protected readonly statusFilters: { value: PlanStatus | ''; label: string }[] = [
    { value: '', label: 'Todos' },
    ...(Object.keys(PLAN_STATUS_LABELS) as PlanStatus[]).map((value) => ({ value, label: PLAN_STATUS_LABELS[value] })),
  ];
  protected readonly filter = signal<PlanStatus | ''>('');
  protected readonly listStatus = signal<LoadStatus>('loading');
  protected readonly plans = signal<PlanSummary[]>([]);
  protected readonly selectedId = signal<string | null>(null);
  protected readonly detailStatus = signal<LoadStatus>('loading');
  protected readonly detail = signal<PlanDetail | null>(null);
  protected readonly planSheet = signal<PlanSheet>(null);
  protected readonly itemSheet = signal<ItemSheet>(null);
  protected readonly confirm = signal<Confirm>(null);
  /** Ítems con el bloque «Documentos» desplegado (se cargan al expandir). */
  protected readonly docsOpen = signal<ReadonlySet<string>>(new Set());
  /** Plans of the current patient with a write in progress ('' = a new plan). */
  private readonly writing = signal<ReadonlySet<string>>(new Set());
  protected readonly saving = computed(() => this.writing().has(this.planSheet()?.kind === 'create' ? '' : (this.selectedId() ?? '')));
  protected readonly formError = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  /** Writes that failed after leaving their form, named after their own plan. They stay until the user dismisses them. */
  protected readonly failures = signal<readonly { text: string; notice: WriteNotice }[]>([]);
  /** Text of the item form to go on from, after coming back from a failure. */
  protected readonly itemDraft = signal<PlanItemBody | null>(null);
  /** Failure to take back once its plan has loaded. */
  private restoring: WriteNotice | null = null;

  /** UX only: the backend enforces document permissions. */
  protected readonly docPerms = computed(() => {
    this.session.user();
    const issue = this.session.hasPermission('document:issue');
    return { read: issue || this.session.hasPermission('document:read'), issue };
  });
  protected readonly canRecord = computed(() => this.canWrite() && !!this.openEncounterId());
  protected readonly editable = computed(() => this.canRecord() && !!this.detail() && !isClosed(this.detail()!.status));
  protected readonly eventsDesc = computed(() => [...(this.detail()?.events ?? [])].reverse());

  protected readonly planForm = this.fb.group({
    title: ['', [Validators.required, Validators.maxLength(150)]],
    objective: ['', Validators.maxLength(4000)],
    alternatives: ['', Validators.maxLength(4000)],
    risks: ['', Validators.maxLength(4000)],
    justification: ['', Validators.maxLength(4000)],
  });
  protected readonly cancelReason = this.fb.control('', Validators.maxLength(300));
  /** What the plan form said when it was opened. */
  private opened = this.planForm.getRawValue();
  private readonly itemForm = viewChild(PlanItemFormComponent);
  /** Any write in progress, whatever plan it belongs to. */
  protected readonly sending = computed(() => this.writing().size > 0);
  protected readonly hasChanges = () => this.sending() || this.formChanged();

  constructor() {
    effect(() => {
      this.patientId();
      untracked(() => this.leavePatient());
    });
    effect(() => {
      this.patientId();
      this.filter();
      untracked(() => this.loadList());
    });
    // After the two effects above, which leave the section as when it opens.
    effect(() => {
      const notice = this.writes.takeResume('plan', this.patientId());
      if (notice) {
        untracked(() => this.restore(notice));
      }
    });
    this.writes.settledLate(this.patientId).subscribe(({ write }) => {
      if (write.form !== 'plan') {
        return;
      }
      const planId = planIdOf(write.context as PlanContext);
      if (!this.selectedId()) {
        this.loadList();
      } else if (this.selectedId() === planId) {
        this.loadDetail(true);
      }
    });
  }

  /** Back to the plan a failed write was sent for: the same sheet, with what was typed and the reason. */
  protected restore(notice: WriteNotice): void {
    const context = notice.write.context as PlanContext;
    if ('sheet' in context && context.sheet.kind === 'create') {
      this.openCreatePlan();
      this.finishRestore(notice);
      return;
    }
    this.restoring = notice;
    this.openPlan(planIdOf(context)!);
  }

  private finishRestore(notice: WriteNotice): void {
    const context = notice.write.context as PlanContext;
    this.writes.dismiss(notice);
    this.failures.update((list) => list.filter((f) => f.notice !== notice));
    if ('sheet' in context) {
      if (context.sheet.kind === 'edit') {
        this.openEditPlan();
      }
      this.planForm.setValue(context.values);
    } else if ('item' in context) {
      const { item } = context;
      const fresh = item.kind === 'edit' ? this.detail()?.items.find((i) => i.id === item.item.id) : undefined;
      this.openItem(item.kind === 'edit' ? { kind: 'edit', item: fresh ?? item.item } : { kind: 'add' });
      this.itemDraft.set(context.body);
    } else {
      this.openConfirm(context.confirm);
      this.cancelReason.setValue(context.reason);
    }
    this.formError.set(notice.state === 'uncertain' ? writeFailure(null, '') : notice.reason);
  }

  /** Nothing of a patient's plans survives the change to another patient. */
  private leavePatient(): void {
    this.detailRead?.unsubscribe();
    this.selectedId.set(null);
    this.detail.set(null);
    this.plans.set([]);
    this.planSheet.set(null);
    this.itemSheet.set(null);
    this.confirm.set(null);
    this.writing.set(new Set());
    this.formError.set(null);
    this.notice.set(null);
    this.failures.set([]);
  }

  protected loadList(): void {
    this.listRead?.unsubscribe();
    this.listStatus.set('loading');
    this.listRead = this.api.list(this.patientId(), this.filter() || undefined).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (list) => {
        this.plans.set(list);
        this.listStatus.set('ready');
      },
      error: () => this.listStatus.set('error'),
    });
  }

  protected openPlan(id: string): void {
    if (this.restoring && planIdOf(this.restoring.write.context as PlanContext) !== id) {
      this.restoring = null;
    }
    this.selectedId.set(id);
    this.detail.set(null);
    this.notice.set(null);
    this.loadDetail();
  }

  protected backToList(): void {
    this.restoring = null;
    this.detailRead?.unsubscribe();
    this.selectedId.set(null);
    this.detail.set(null);
    this.notice.set(null);
    this.loadList();
  }

  protected loadDetail(quiet = false): void {
    const id = this.selectedId();
    if (!id) {
      return;
    }
    this.detailRead?.unsubscribe();
    if (!quiet) {
      this.detailStatus.set('loading');
    }
    this.detailRead = this.api.get(this.patientId(), id).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (d) => {
        if (d?.id !== id) {
          this.detailStatus.set('error');
          return;
        }
        this.detail.set(d);
        this.detailStatus.set('ready');
        const restoring = this.restoring;
        if (restoring) {
          this.restoring = null;
          this.finishRestore(restoring);
        }
      },
      error: () => this.detailStatus.set('error'),
    });
  }

  // ---- labels ----
  protected planLabel(s: PlanStatus): string {
    return PLAN_STATUS_LABELS[s];
  }
  protected itemLabel(s: ItemStatus): string {
    return ITEM_STATUS_LABELS[s];
  }
  protected tone(s: PlanStatus | ItemStatus): BadgeTone {
    return STATUS_TONES[s];
  }
  protected readonly eventLabel = eventLabel;
  protected readonly statusText = statusText;
  protected readonly surfaceLabel = surfaceLabel;

  protected when(iso: string): string {
    return formatDateTime(iso, this.zone());
  }

  protected progress(c: PlanSummary['itemCounts']): string {
    const active = c.total - c.cancelled;
    return active > 0 ? `${c.done} de ${active} ítems realizados` : 'Sin ítems activos';
  }

  protected percent(c: PlanSummary['itemCounts']): number {
    const active = c.total - c.cancelled;
    return active > 0 ? Math.round((c.done / active) * 100) : 0;
  }

  protected itemTarget(item: PlanItem): string {
    if (!item.toothCode) {
      return 'Sin pieza';
    }
    return item.surface ? `Pieza ${item.toothCode}, ${surfaceLabel(item.surface as Surface)}` : `Pieza ${item.toothCode}`;
  }

  // ---- plan form ----
  private formChanged(): boolean {
    return (
      (!!this.planSheet() && !sameValues(this.planForm.getRawValue(), this.opened)) ||
      (!!this.itemSheet() && !!this.itemForm()?.hasChanges()) ||
      (!!this.confirm() && this.cancelReason.value.trim() !== '')
    );
  }

  /** Only one of the three sheets can be open. */
  protected closeSheet(): void {
    this.unsaved.whenCanClose(() => {
      this.planSheet.set(null);
      this.itemSheet.set(null);
      this.confirm.set(null);
    });
  }

  private openPlanSheet(sheet: PlanSheet, values: typeof this.opened): void {
    this.planForm.reset(values);
    this.opened = values;
    this.formError.set(null);
    this.planSheet.set(sheet);
  }

  protected openCreatePlan(): void {
    this.openPlanSheet({ kind: 'create' }, { title: '', objective: '', alternatives: '', risks: '', justification: '' });
  }

  protected openEditPlan(): void {
    const d = this.detail();
    if (!d) {
      return;
    }
    this.openPlanSheet({ kind: 'edit', planId: d.id }, {
      title: d.title,
      objective: d.objective ?? '',
      alternatives: d.alternatives ?? '',
      risks: d.risks ?? '',
      justification: d.justification ?? '',
    });
  }

  protected submitPlan(): void {
    const sheet = this.planSheet();
    if (!sheet || !this.canRecord() || this.saving()) {
      return;
    }
    if (this.planForm.invalid || this.planForm.controls.title.value.trim() === '') {
      this.planForm.markAllAsTouched();
      return;
    }
    const v = this.planForm.getRawValue();
    const text = (x: string) => (x.trim() ? { value: x.trim() } : null);
    const base = {
      title: v.title.trim(),
      ...(text(v.objective) ? { objective: v.objective.trim() } : {}),
      ...(text(v.alternatives) ? { alternatives: v.alternatives.trim() } : {}),
      ...(text(v.risks) ? { risks: v.risks.trim() } : {}),
      ...(text(v.justification) ? { justification: v.justification.trim() } : {}),
    };
    const form = { isOpen: () => this.planSheet() === sheet, close: () => this.planSheet.set(null) };
    if (sheet.kind === 'create') {
      this.run(this.api.create(this.patientId(), base), 'Plan creado.', {
        planId: null, planTitle: base.title, what: 'plan de tratamiento nuevo', context: { sheet, values: v }, ...form,
      });
      return;
    }
    const d = this.planOf(sheet);
    if (d) {
      this.run(this.api.update(this.patientId(), d.id, { ...base, version: d.version }), 'Plan actualizado.', {
        planId: d.id,
        planTitle: d.title,
        what: 'cambios de un plan de tratamiento',
        context: { sheet, values: v },
        ...form,
      });
    }
  }

  /** The plan on screen, only if it is the one the form was opened for. */
  private planOf(form: { planId: string }): PlanDetail | null {
    const d = this.detail();
    return d && d.id === form.planId && this.selectedId() === form.planId ? d : null;
  }

  // ---- item form ----
  protected openItem(action: ItemAction): void {
    const d = this.detail();
    if (!d) {
      return;
    }
    this.formError.set(null);
    this.itemDraft.set(null);
    this.itemSheet.set({ ...action, planId: d.id });
  }

  protected toggleDocs(itemId: string): void {
    this.docsOpen.update((set) => {
      const next = new Set(set);
      if (!next.delete(itemId)) {
        next.add(itemId);
      }
      return next;
    });
  }

  /** Procedimientos para los que el backend acepta emitir documentos nuevos (ítem y plan abiertos). */
  protected canIssueFor(item: PlanItem): boolean {
    const d = this.detail();
    return this.docPerms().issue && !!d && !isClosed(d.status) && (item.status === 'PENDIENTE' || item.status === 'EN_CURSO');
  }

  protected submitItem(body: PlanItemBody): void {
    const sheet = this.itemSheet();
    const d = sheet && this.planOf(sheet);
    if (!sheet || !d || !this.canRecord() || this.saving()) {
      return;
    }
    const target: WriteTarget = {
      planId: d.id,
      planTitle: d.title,
      what: sheet.kind === 'add' ? 'ítem nuevo de un plan de tratamiento' : 'cambios de un ítem del plan de tratamiento',
      context: { item: sheet, body },
      isOpen: () => this.itemSheet() === sheet,
      close: () => this.itemSheet.set(null),
    };
    if (sheet.kind === 'add') {
      this.run(this.api.addItem(this.patientId(), d.id, body), 'Ítem agregado.', target);
    } else {
      this.run(
        this.api.updateItem(this.patientId(), d.id, sheet.item.id, { ...body, version: sheet.item.version }),
        'Ítem actualizado.',
        target,
      );
    }
  }

  // ---- the patient's answer ----
  protected accept(): void {
    const d = this.detail();
    if (!d || !this.canRecord() || this.sending()) {
      return;
    }
    // No sheet to come back to: a failure is shown with the plan's name, and the button is still there to repeat it.
    this.run(this.api.decide(this.patientId(), d.id, true), 'Aceptación registrada.', {
      planId: d.id,
      planTitle: d.title,
      what: 'aceptación de un plan de tratamiento',
      context: { confirm: { kind: 'plan', planId: d.id }, reason: '' },
      isOpen: () => false,
      close: () => undefined,
    });
  }

  // ---- cancel ----
  protected openConfirm(action: ConfirmAction): void {
    const d = this.detail();
    if (!d) {
      return;
    }
    this.cancelReason.reset('');
    this.formError.set(null);
    this.confirm.set({ ...action, planId: d.id });
  }

  protected submitCancel(): void {
    const c = this.confirm();
    const d = c && this.planOf(c);
    if (!c || !d || !this.canRecord() || this.saving() || this.cancelReason.invalid) {
      return;
    }
    const reason = this.cancelReason.value.trim() || undefined;
    const target: WriteTarget = {
      planId: d.id,
      planTitle: d.title,
      what: c.kind === 'reject' ? 'rechazo de un plan de tratamiento' : c.kind === 'plan' ? 'cancelación de un plan de tratamiento' : 'cancelación de un ítem del plan de tratamiento',
      context: { confirm: c, reason: this.cancelReason.value },
      isOpen: () => this.confirm() === c,
      close: () => this.confirm.set(null),
    };
    if (c.kind === 'reject') {
      this.run(this.api.decide(this.patientId(), d.id, false, reason), 'Rechazo registrado.', target);
    } else if (c.kind === 'plan') {
      this.run(this.api.cancel(this.patientId(), d.id, reason), 'Plan cancelado.', target);
    } else {
      this.run(this.api.cancelItem(this.patientId(), d.id, c.item.id, reason), 'Ítem cancelado.', target);
    }
  }

  /**
   * Runs a write that belongs to `target`. Its result only touches the form and the plan it started from: if the user is
   * already somewhere else, a success just refreshes and a failure is reported with the name of its own plan.
   */
  private run(request: Observable<unknown>, message: string, target: WriteTarget): void {
    const patientId = this.patientId();
    const key = target.planId ?? '';
    const finish = () =>
      this.writing.update((set) => {
        const next = new Set(set);
        next.delete(key);
        return next;
      });
    this.writing.update((set) => new Set(set).add(key));
    this.formError.set(null);
    const write: ClinicalWrite<PlanContext> = { patientId, section: 'plan', form: 'plan', what: target.what, context: target.context };
    request.pipe(this.writes.track(write, this.destroyRef)).subscribe({
      next: (res) => {
        if (this.patientId() !== patientId) {
          return;
        }
        finish();
        const wasOpen = target.isOpen();
        if (wasOpen) {
          target.close();
        }
        const newId = (res as { id?: string } | null)?.id;
        if (target.planId === null && wasOpen && newId) {
          this.openPlan(newId);
          this.notice.set(message);
        } else if (this.selectedId() === target.planId) {
          this.notice.set(message);
          if (target.planId) {
            this.loadDetail(true);
          } else {
            this.loadList();
          }
        } else if (!this.selectedId()) {
          this.loadList();
        }
        this.changed.emit();
      },
      error: (error) => {
        if (this.patientId() !== patientId) {
          this.writes.report(write, error);
          return;
        }
        finish();
        const uncertain = isUncertain(error);
        const text = writeFailure(error, writeErrorMessage(error, 'No se pudo guardar el cambio. Inténtalo de nuevo.'));
        if (target.isOpen()) {
          this.formError.set(text);
        } else {
          const notice: WriteNotice = { write, state: uncertain ? 'uncertain' : 'failed', reason: text };
          const lead = uncertain ? 'Sin confirmar: un cambio' : 'No se guardó un cambio';
          this.failures.update((list) => [...list, { text: `${lead} del plan «${target.planTitle}». ${text}`, notice }]);
        }
        if ((uncertain || (error instanceof HttpErrorResponse && error.status === 409)) && target.planId && this.selectedId() === target.planId) {
          this.loadDetail(true);
        } else if (uncertain && !this.selectedId()) {
          this.loadList(); // reads only: shows whether the plan is already there
        }
      },
    });
  }
}
