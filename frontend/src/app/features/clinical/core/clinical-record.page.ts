import { ChangeDetectionStrategy, Component, DestroyRef, ElementRef, OnInit, computed, inject, input, linkedSignal, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { Subscription, switchMap, tap } from 'rxjs';
import { SessionService } from '../../../core/auth/session.service';
import { IconComponent } from '../../../shared/ui/icon.component';
import { StateMessageComponent } from '../../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../../shared/ui/status-badge.component';
import { TabsComponent } from '../../../shared/ui/tabs.component';
import { formatDate } from '../../../shared/util/format';
import { PatientResponse } from '../../patients/patient.models';
import { PatientsApi } from '../../patients/patients-api.service';
import { DiagnosesSectionComponent } from '../diagnoses/diagnoses-section.component';
import { LinkedDocumentsComponent } from '../../documents/patient/linked-documents.component';
import { OrthodonticsSectionComponent } from '../orthodontics/orthodontics-section.component';
import { PlansSectionComponent } from '../plans/plans-section.component';
import { UnsavedChanges } from '../../../core/navigation/unsaved-changes.service';
import { whileOpen } from '../../../core/navigation/while-open';
import { ClinicalRecordApi } from '../clinical-record.api';
import { ClinicalSummary, ClinicalSummaryResponse } from '../clinical-record.models';
import { AnamnesisSectionComponent } from './anamnesis-section.component';
import { ClinicalEntriesSectionComponent } from './clinical-entries-section.component';
import { ClinicalAlertsComponent } from './clinical-alerts.component';
import { clinicalError } from './clinical-errors';
import { ClinicalWrites } from './clinical-writes.service';
import { EncountersSectionComponent } from './encounters-section.component';
import { SummarySectionComponent } from './summary-section.component';
import { TimelineSectionComponent } from './timeline-section.component';
import { OdontogramSectionComponent } from '../odontogram/odontogram-section.component';
import { ODONTOGRAM_ENABLED } from './odontogram-feature';

export type ClinicalSection = 'resumen' | 'anamnesis' | 'atenciones' | 'odontograma' | 'diagnosticos' | 'plan' | 'ortodoncia' | 'documentos' | 'linea';

/** Lugar de la historia al que lleva un registro del resumen o de la línea de tiempo. */
export interface RecordTarget {
  section: ClinicalSection;
  encounterId?: string;
}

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
    TabsComponent,
    IconComponent,
    RouterLink,
    StateMessageComponent,
    StatusBadgeComponent,
    ClinicalAlertsComponent,
    SummarySectionComponent,
    AnamnesisSectionComponent,
    ClinicalEntriesSectionComponent,
    EncountersSectionComponent,
    TimelineSectionComponent,
    DiagnosesSectionComponent,
    OdontogramSectionComponent,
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
  private readonly unsaved = inject(UnsavedChanges);
  private readonly destroyRef = inject(DestroyRef);
  private readonly router = inject(Router);
  private readonly writes = inject(ClinicalWrites);

  /** Route parameter :id (the patient). */
  readonly id = input.required<string>();
  /** `?seccion=` y `?atencion=`: solo un nombre de sección y un identificador, para volver al mismo lugar. */
  readonly seccion = input<string>();
  readonly atencion = input<string>();

  /** La pestaña Documentos solo se ofrece a quien puede consultar o emitir documentos (el backend vuelve a validar). */
  private readonly odontogram = inject(ODONTOGRAM_ENABLED);
  protected readonly sections = computed(() => {
    this.session.user();
    const canDocs = this.session.hasPermission('document:read') || this.session.hasPermission('document:issue');
    return SECTIONS.filter((s) => (s.id !== 'documentos' || canDocs) && (s.id !== 'odontograma' || this.odontogram));
  });
  protected readonly formatDate = formatDate;
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly patient = signal<PatientResponse | null>(null);
  protected readonly summaryResponse = signal<ClinicalSummaryResponse | null>(null);
  /** La dirección manda; una sección desconocida o sin permiso equivale a Resumen. */
  protected readonly section = linkedSignal<ClinicalSection>(() => this.sections().find((s) => s.id === this.seccion())?.id ?? 'resumen');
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
  /** El resumen en pantalla es anterior a la última acción porque no se pudo volver a consultar. */
  protected readonly stale = signal(false);
  private refreshing?: Subscription;
  private readonly panel = viewChild<ElementRef<HTMLElement>>('panel');

  constructor() {
    // Applied after leaving its form: the alerts and the open encounter may have changed.
    this.writes.settledLate(this.id).subscribe(() => this.refresh());
  }

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.status.set('loading');
    this.patients
      .get(this.id())
      .pipe(
        tap((p) => this.patient.set(p)),
        switchMap(() => this.api.summary(this.id())),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: (s) => {
          this.summaryResponse.set(s);
          this.status.set('ready');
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
    this.refreshing?.unsubscribe(); // solo vale la última consulta
    this.refreshing = this.api.summary(this.id()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (s) => {
        this.summaryResponse.set(s);
        this.stale.set(false);
      },
      error: () => this.stale.set(true),
    });
  }

  protected openRecord(): void {
    if (this.opening()) {
      return;
    }
    this.opening.set(true);
    this.openError.set(null);
    this.api.open(this.id()).pipe(whileOpen(this.destroyRef)).subscribe({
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
    if (id !== this.section() && this.sections().some((s) => s.id === id)) {
      this.unsaved.whenCanLeave(() => this.go(id as ClinicalSection));
    }
  }

  protected go(section: ClinicalSection, encounterId: string | null = null): void {
    this.section.set(section);
    void this.router.navigate([], { queryParams: { seccion: section === 'resumen' ? null : section, atencion: encounterId } });
  }

  /** Desde un enlace del contenido: el enlace desaparece, así que el foco pasa a la sección abierta. */
  protected open(target: RecordTarget): void {
    this.go(target.section, target.encounterId ?? null);
    this.panel()?.nativeElement.focus({ preventScroll: true });
  }

  /** El selector conserva la sección actual hasta que el cambio se confirme. */
  protected pick(control: HTMLSelectElement): void {
    const id = control.value;
    control.value = this.section();
    this.select(id);
  }
}
