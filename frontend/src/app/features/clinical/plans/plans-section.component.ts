import { ChangeDetectionStrategy, Component, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Observable } from 'rxjs';
import { HttpErrorResponse } from '@angular/common/http';
import { ClinicTimezone } from '../../agenda/clinic-timezone.service';
import { ServiceResponse } from '../../services/service.models';
import { ServicesApi } from '../../services/services-api.service';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { formatDateTime } from '../../../shared/util/format';
import { writeErrorMessage } from '../diagnoses/clinical-errors';
import { ALL_TEETH, SURFACES, Surface, surfaceLabel } from '../odontogram/odontogram.models';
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
type PlanSheet = 'create' | 'edit' | null;
type ItemSheet = { kind: 'add' } | { kind: 'edit'; item: PlanItem } | null;
type Confirm = { kind: 'plan' } | { kind: 'item'; item: PlanItem } | null;

/** Treatment plans (RF-027): list, detail with items and event log, and editing while an encounter is open. */
@Component({
  selector: 'sn-plans-section',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent],
  templateUrl: './plans-section.component.html',
  styleUrl: './plans-section.component.scss',
})
export class PlansSectionComponent {
  private readonly api = inject(PlansApi);
  private readonly servicesApi = inject(ServicesApi);
  private readonly fb = inject(FormBuilder).nonNullable;
  private readonly zone = inject(ClinicTimezone).zone;

  readonly patientId = input.required<string>();
  /** Id of the OPEN encounter being worked on; null = read-only. */
  readonly openEncounterId = input<string | null>(null);
  readonly canWrite = input(false);
  /** Emitted after any successful write so the host can refresh its summary. */
  readonly changed = output<void>();

  protected readonly teeth = ALL_TEETH;
  protected readonly surfaces = SURFACES;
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
  protected readonly services = signal<ServiceResponse[] | null>(null);
  protected readonly servicesFailed = signal(false);
  protected readonly saving = signal(false);
  protected readonly formError = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);

  protected readonly canRecord = computed(() => this.canWrite() && !!this.openEncounterId());
  protected readonly editable = computed(() => this.canRecord() && !!this.detail() && !isClosed(this.detail()!.status));
  protected readonly eventsDesc = computed(() => [...(this.detail()?.events ?? [])].reverse());

  protected readonly planForm = this.fb.group({
    title: ['', [Validators.required, Validators.maxLength(150)]],
    objective: ['', Validators.maxLength(4000)],
    alternatives: ['', Validators.maxLength(4000)],
    risks: ['', Validators.maxLength(4000)],
  });
  protected readonly itemForm = this.fb.group({
    description: ['', [Validators.required, Validators.maxLength(300)]],
    serviceId: [''],
    toothCode: [''],
    surface: [''],
    plannedSessions: [1, [Validators.required, Validators.min(1), Validators.max(50)]],
  });
  protected readonly cancelReason = this.fb.control('', Validators.maxLength(300));

  constructor() {
    effect(() => {
      this.patientId();
      this.filter();
      untracked(() => this.loadList());
    });
  }

  protected loadList(): void {
    this.listStatus.set('loading');
    this.api.list(this.patientId(), this.filter() || undefined).subscribe({
      next: (list) => {
        this.plans.set(list);
        this.listStatus.set('ready');
      },
      error: () => this.listStatus.set('error'),
    });
  }

  protected openPlan(id: string): void {
    this.selectedId.set(id);
    this.notice.set(null);
    this.loadDetail();
  }

  protected backToList(): void {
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
    if (!quiet) {
      this.detailStatus.set('loading');
    }
    this.api.get(this.patientId(), id).subscribe({
      next: (d) => {
        this.detail.set(d);
        this.detailStatus.set('ready');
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
  protected openCreatePlan(): void {
    this.planForm.reset({ title: '', objective: '', alternatives: '', risks: '' });
    this.formError.set(null);
    this.planSheet.set('create');
  }

  protected openEditPlan(): void {
    const d = this.detail();
    if (!d) {
      return;
    }
    this.planForm.reset({
      title: d.title,
      objective: d.objective ?? '',
      alternatives: d.alternatives ?? '',
      risks: d.risks ?? '',
    });
    this.formError.set(null);
    this.planSheet.set('edit');
  }

  protected submitPlan(): void {
    const mode = this.planSheet();
    if (!mode || !this.canRecord() || this.saving()) {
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
    };
    if (mode === 'create') {
      this.run(this.api.create(this.patientId(), base), 'Plan creado.', () => this.planSheet.set(null), true);
    } else {
      const d = this.detail()!;
      this.run(
        this.api.update(this.patientId(), d.id, { ...base, version: d.version }),
        'Plan actualizado.',
        () => this.planSheet.set(null),
      );
    }
  }

  // ---- item form ----
  protected openItem(sheet: NonNullable<ItemSheet>): void {
    if (this.services() === null && !this.servicesFailed()) {
      this.servicesApi.list(true).subscribe({
        next: (list) => this.services.set(list),
        error: () => {
          this.services.set([]);
          this.servicesFailed.set(true);
        },
      });
    }
    const item = sheet.kind === 'edit' ? sheet.item : null;
    this.itemForm.reset({
      description: item?.description ?? '',
      serviceId: item?.serviceId ?? '',
      toothCode: item?.toothCode ? String(item.toothCode) : '',
      surface: item?.surface ?? '',
      plannedSessions: item?.plannedSessions ?? 1,
    });
    this.formError.set(null);
    this.itemSheet.set(sheet);
  }

  protected onToothChange(): void {
    if (!this.itemForm.controls.toothCode.value) {
      this.itemForm.controls.surface.setValue('');
    }
  }

  protected submitItem(): void {
    const sheet = this.itemSheet();
    const d = this.detail();
    if (!sheet || !d || !this.canRecord() || this.saving()) {
      return;
    }
    if (this.itemForm.invalid || this.itemForm.controls.description.value.trim() === '') {
      this.itemForm.markAllAsTouched();
      return;
    }
    const v = this.itemForm.getRawValue();
    const body: PlanItemBody = {
      description: v.description.trim(),
      ...(v.serviceId ? { serviceId: v.serviceId } : {}),
      ...(v.toothCode ? { toothCode: Number(v.toothCode) } : {}),
      ...(v.toothCode && v.surface ? { surface: v.surface as Surface } : {}),
      plannedSessions: Number(v.plannedSessions),
    };
    const close = () => this.itemSheet.set(null);
    if (sheet.kind === 'add') {
      this.run(this.api.addItem(this.patientId(), d.id, body), 'Ítem agregado.', close);
    } else {
      this.run(
        this.api.updateItem(this.patientId(), d.id, sheet.item.id, { ...body, version: sheet.item.version }),
        'Ítem actualizado.',
        close,
      );
    }
  }

  // ---- cancel ----
  protected openConfirm(c: NonNullable<Confirm>): void {
    this.cancelReason.reset('');
    this.formError.set(null);
    this.confirm.set(c);
  }

  protected submitCancel(): void {
    const c = this.confirm();
    const d = this.detail();
    if (!c || !d || !this.canRecord() || this.saving() || this.cancelReason.invalid) {
      return;
    }
    const reason = this.cancelReason.value.trim() || undefined;
    const close = () => this.confirm.set(null);
    if (c.kind === 'plan') {
      this.run(this.api.cancel(this.patientId(), d.id, reason), 'Plan cancelado.', close);
    } else {
      this.run(this.api.cancelItem(this.patientId(), d.id, c.item.id, reason), 'Ítem cancelado.', close);
    }
  }

  /** Runs a write; on success refreshes the detail/list and notifies the host; on error keeps the sheet open. */
  private run(request: Observable<unknown>, message: string, close: () => void, created = false): void {
    this.saving.set(true);
    this.formError.set(null);
    request.subscribe({
      next: (res) => {
        this.saving.set(false);
        close();
        this.notice.set(message);
        const newId = (res as { id?: string } | null)?.id;
        if (created && newId) {
          this.openPlan(newId);
          this.notice.set(message);
        } else if (this.selectedId()) {
          this.loadDetail(true);
        } else {
          this.loadList();
        }
        this.changed.emit();
      },
      error: (error) => {
        this.saving.set(false);
        this.formError.set(writeErrorMessage(error, 'No se pudo guardar el cambio. Inténtalo de nuevo.'));
        if (error instanceof HttpErrorResponse && error.status === 409 && this.selectedId()) {
          this.loadDetail(true);
        }
      },
    });
  }
}
