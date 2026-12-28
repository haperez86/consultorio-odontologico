import { ChangeDetectionStrategy, Component, OnInit, inject, input, output, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ServiceResponse } from '../../services/service.models';
import { ServicesApi } from '../../services/services-api.service';
import { SheetComponent } from '../../../shared/ui/sheet.component';
import { StickyActionsComponent } from '../../../shared/ui/sticky-actions.component';
import { sameValues } from '../core/form-changes';
import { ALL_TEETH, SURFACES, Surface } from '../odontogram/odontogram.models';
import { PlanItem, PlanItemBody } from './plans.models';

export interface PlanItemFormValue {
  body: PlanItemBody;
  /** Solo cuando `planTitleRequired`: el nombre que el usuario escribió para el plan nuevo. */
  planTitle?: string;
}

/**
 * Formulario de ítem del plan (RF-027), compartido entre el Plan y el flujo de consentimiento: mismos campos y mismas
 * validaciones. No guarda nada por sí mismo: emite el cuerpo validado y el host llama a la API.
 */
@Component({
  selector: 'sn-plan-item-form',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, SheetComponent, StickyActionsComponent],
  templateUrl: './plan-item-form.component.html',
  styleUrl: './plan-item-form.component.scss',
})
export class PlanItemFormComponent implements OnInit {
  private readonly servicesApi = inject(ServicesApi);
  private readonly fb = inject(FormBuilder).nonNullable;

  readonly heading = input('Agregar ítem');
  readonly submitLabel = input('Guardar ítem');
  /** Ítem existente a editar; null = ítem nuevo. */
  readonly item = input<PlanItem | null>(null);
  /** What had been typed when the save was sent, to go on from there. */
  readonly draft = input<PlanItemBody | null>(null);
  readonly saving = input(false);
  readonly error = input<string | null>(null);
  /** Pide además el nombre del plan (no hay plan abierto donde agregar el ítem). */
  readonly planTitleRequired = input(false);

  readonly save = output<PlanItemFormValue>();
  readonly closed = output<void>();

  protected readonly teeth = ALL_TEETH;
  protected readonly surfaces = SURFACES;
  protected readonly services = signal<ServiceResponse[]>([]);
  protected readonly servicesFailed = signal(false);

  protected readonly itemForm = this.fb.group({
    description: ['', [Validators.required, Validators.maxLength(300)]],
    serviceId: [''],
    toothCode: [''],
    surface: [''],
    anatomicalArea: ['', Validators.maxLength(100)],
    plannedSessions: [1, [Validators.required, Validators.min(1), Validators.max(50)]],
  });
  protected readonly planTitle = this.fb.control('', [Validators.required, Validators.maxLength(150)]);

  /** What the form said when it was opened. */
  private opened: Record<string, unknown> = {};

  /** For the host, which decides what closing the form means. */
  hasChanges(): boolean {
    return !sameValues(this.itemForm.getRawValue(), this.opened) || this.planTitle.value.trim() !== '';
  }

  ngOnInit(): void {
    this.servicesApi.list(true).subscribe({
      next: (list) => this.services.set(list),
      error: () => {
        this.services.set([]);
        this.servicesFailed.set(true);
      },
    });
    const item = this.item();
    this.itemForm.reset({
      description: item?.description ?? '',
      serviceId: item?.serviceId ?? '',
      toothCode: item?.toothCode ? String(item.toothCode) : '',
      surface: item?.surface ?? '',
      anatomicalArea: item?.anatomicalArea ?? '',
      plannedSessions: item?.plannedSessions ?? 1,
    });
    this.opened = this.itemForm.getRawValue();
    const draft = this.draft();
    if (draft) {
      this.itemForm.setValue({
        description: draft.description,
        serviceId: draft.serviceId ?? '',
        toothCode: draft.toothCode ? String(draft.toothCode) : '',
        surface: draft.surface ?? '',
        anatomicalArea: draft.anatomicalArea ?? '',
        plannedSessions: draft.plannedSessions ?? 1,
      });
    }
  }

  protected onToothChange(): void {
    if (!this.itemForm.controls.toothCode.value) {
      this.itemForm.controls.surface.setValue('');
    }
  }

  protected submit(): void {
    if (this.saving()) {
      return;
    }
    const needsTitle = this.planTitleRequired();
    const titleBad = needsTitle && (this.planTitle.invalid || this.planTitle.value.trim() === '');
    if (this.itemForm.invalid || this.itemForm.controls.description.value.trim() === '' || titleBad) {
      this.itemForm.markAllAsTouched();
      this.planTitle.markAsTouched();
      return;
    }
    const v = this.itemForm.getRawValue();
    const body: PlanItemBody = {
      description: v.description.trim(),
      ...(v.serviceId ? { serviceId: v.serviceId } : {}),
      ...(v.toothCode ? { toothCode: Number(v.toothCode) } : {}),
      ...(v.toothCode && v.surface ? { surface: v.surface as Surface } : {}),
      plannedSessions: Number(v.plannedSessions),
      ...(v.anatomicalArea.trim() ? { anatomicalArea: v.anatomicalArea.trim() } : {}),
    };
    this.save.emit(needsTitle ? { body, planTitle: this.planTitle.value.trim() } : { body });
  }
}
