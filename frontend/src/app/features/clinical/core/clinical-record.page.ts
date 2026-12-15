import { ChangeDetectionStrategy, Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { SessionService } from '../../../core/auth/session.service';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { formatDate } from '../../../shared/util/format';
import { PatientResponse } from '../../patients/patient.models';
import { PatientsApi } from '../../patients/patients-api.service';
import { DiagnosesSectionComponent } from '../diagnoses/diagnoses-section.component';
import { OdontogramSectionComponent } from '../odontogram/odontogram-section.component';
import { LinkedDocumentsComponent } from '../../documents/patient/linked-documents.component';
import { OrthodonticsSectionComponent } from '../orthodontics/orthodontics-section.component';
import { PlansSectionComponent } from '../plans/plans-section.component';
import { ClinicalRecordApi } from '../clinical-record.api';
import { ClinicalSummary, ClinicalSummaryResponse } from '../clinical-record.models';
import { AnamnesisSectionComponent } from './anamnesis-section.component';
import { ClinicalEntriesSectionComponent } from './clinical-entries-section.component';
import { clinicalError } from './clinical-errors';
import { EncountersSectionComponent } from './encounters-section.component';
import { SummarySectionComponent } from './summary-section.component';
import { TimelineSectionComponent } from './timeline-section.component';

export type ClinicalSection = 'resumen' | 'anamnesis' | 'atenciones' | 'odontograma' | 'diagnosticos' | 'plan' | 'ortodoncia' | 'documentos' | 'linea';

export const SECTIONS: { id: ClinicalSection; label: string }[] = [
  { id: 'resumen', label: 'Resumen' },
  { id: 'anamnesis', label: 'Anamnesis' },
  { id: 'atenciones', label: 'Atenciones' },
  { id: 'odontograma', label: 'Odontograma' },
  { id: 'diagnosticos', label: 'Diagnósticos' },
  { id: 'plan', label: 'Plan' },
  { id: 'ortodoncia', label: 'Ortodoncia' },
  { id: 'documentos', label: 'Documentos' },
  { id: 'linea', label: 'Línea de tiempo' },
];

/**
 * Historia clínica del paciente (F2). Encabezado + banda de alertas siempre visibles,
 * navegación por secciones (pestañas desde tablet, selector en móvil) y una sección a la vez.
 */
@Component({
  selector: 'app-clinical-record-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    RouterLink,
    StateMessageComponent,
    StatusBadgeComponent,
    SummarySectionComponent,
    AnamnesisSectionComponent,
    ClinicalEntriesSectionComponent,
    EncountersSectionComponent,
    TimelineSectionComponent,
    OdontogramSectionComponent,
    DiagnosesSectionComponent,
    PlansSectionComponent,
    OrthodonticsSectionComponent,
    LinkedDocumentsComponent,
  ],
  templateUrl: './clinical-record.page.html',
  styleUrl: './clinical-record.page.scss',
})
export class ClinicalRecordPage implements OnInit {
  private readonly api = inject(ClinicalRecordApi);
  private readonly patients = inject(PatientsApi);
  private readonly session = inject(SessionService);

  /** Route parameter :id (the patient). */
  readonly id = input.required<string>();

  /** La pestaña Documentos solo se ofrece a quien puede consultar o emitir documentos (el backend vuelve a validar). */
  protected readonly sections = computed(() => {
    this.session.user();
    const canDocs = this.session.hasPermission('document:read') || this.session.hasPermission('document:issue');
    return SECTIONS.filter((s) => s.id !== 'documentos' || canDocs);
  });
  protected readonly formatDate = formatDate;
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly patient = signal<PatientResponse | null>(null);
  protected readonly summaryResponse = signal<ClinicalSummaryResponse | null>(null);
  protected readonly section = signal<ClinicalSection>('resumen');
  protected readonly opening = signal(false);
  protected readonly openError = signal<string | null>(null);

  protected readonly perms = computed(() => {
    this.session.user();
    return { write: this.session.hasPermission('clinical:write'), close: this.session.hasPermission('clinical:close') };
  });
  protected readonly userId = computed(() => this.session.user()?.id ?? null);
  /** Inactive patients are read-only. */
  protected readonly active = computed(() => this.patient()?.status === 'ACTIVE');
  protected readonly canWrite = computed(() => this.perms().write && this.active());
  protected readonly summary = computed<ClinicalSummary | null>(() => {
    const s = this.summaryResponse();
    return s && s.opened ? s : null;
  });
  protected readonly openEncounterId = computed(() => {
    const oe = this.summary()?.openEncounter;
    return oe && this.canWrite() && String(oe.professional.id) === String(this.userId()) ? oe.id : null;
  });
  protected readonly hasAlerts = computed(() => {
    const a = this.summary()?.alerts;
    return !!a && (a.allergies.length > 0 || a.medications.length > 0 || a.conditions.length > 0);
  });

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.status.set('loading');
    this.patients.get(this.id()).subscribe({
      next: (p) => {
        this.patient.set(p);
        this.api.summary(this.id()).subscribe({
          next: (s) => {
            this.summaryResponse.set(s);
            this.status.set('ready');
          },
          error: (e) => this.fail(e),
        });
      },
      error: (e) => this.fail(e),
    });
  }

  private fail(e: unknown): void {
    this.loadError.set(clinicalError(e, 'No se pudo cargar la historia clínica.'));
    this.status.set('error');
  }

  /** Refreshes the summary (alerts, open encounter, counts) without leaving the current section. */
  protected refresh(): void {
    this.api.summary(this.id()).subscribe({
      next: (s) => this.summaryResponse.set(s),
      error: () => undefined,
    });
  }

  protected openRecord(): void {
    if (this.opening()) {
      return;
    }
    this.opening.set(true);
    this.openError.set(null);
    this.api.open(this.id()).subscribe({
      next: (s) => {
        this.opening.set(false);
        this.summaryResponse.set(s);
      },
      error: (e) => {
        this.opening.set(false);
        this.openError.set(clinicalError(e, 'No se pudo abrir la historia clínica.'));
      },
    });
  }

  protected select(id: string): void {
    if (this.sections().some((s) => s.id === id)) {
      this.section.set(id as ClinicalSection);
    }
  }

  protected onTabKey(event: KeyboardEvent, index: number): void {
    const step = event.key === 'ArrowRight' ? 1 : event.key === 'ArrowLeft' ? -1 : 0;
    if (step === 0) {
      return;
    }
    event.preventDefault();
    const tabs = this.sections();
    const next = tabs[(index + step + tabs.length) % tabs.length];
    this.section.set(next.id);
    queueMicrotask(() => document.getElementById('tab-' + next.id)?.focus());
  }
}
