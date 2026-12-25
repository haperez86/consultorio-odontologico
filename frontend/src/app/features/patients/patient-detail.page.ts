import { ChangeDetectionStrategy, Component, DestroyRef, computed, effect, inject, input, signal, untracked, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { whileOpen } from '../../core/navigation/while-open';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { SessionService } from '../../core/auth/session.service';
import { IconComponent } from '../../shared/ui/icon.component';
import { NoticeComponent } from '../../shared/ui/notice.component';
import { SheetComponent } from '../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';
import { errorMessage } from '../../shared/util/http-errors';
import { formatDate, formatDateTime } from '../../shared/util/format';
import { ConsentSectionComponent } from './consent-section.component';
import { PatientAppointmentsSlot } from './patient-appointments.slot';
import { PatientResponse, PatientSavedInfo, RepresentativeResponse, SEX_LABELS } from './patient.models';
import { PatientsApi } from './patients-api.service';
import { PreferencesSectionComponent } from './preferences-section.component';
import { RepresentativesSectionComponent } from './representatives-section.component';

/**
 * Ficha del paciente (S1-S4): identidad y acciones, accesos, citas, datos, privacidad y autorizaciones, administración.
 * Cada bloque carga sus datos por separado y según permisos de UX (el backend autoriza).
 */
@Component({
  selector: 'app-patient-detail-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    ReactiveFormsModule,
    RouterLink,
    IconComponent,
    NoticeComponent,
    SheetComponent,
    StateMessageComponent,
    StatusBadgeComponent,
    StickyActionsComponent,
    RepresentativesSectionComponent,
    ConsentSectionComponent,
    PreferencesSectionComponent,
    PatientAppointmentsSlot,
  ],
  templateUrl: './patient-detail.page.html',
  styleUrl: './patient-detail.page.scss',
})
export class PatientDetailPage {
  private readonly destroyRef = inject(DestroyRef);
  private readonly api = inject(PatientsApi);
  private readonly session = inject(SessionService);
  private readonly fb = inject(FormBuilder);

  /** Parámetro de ruta :id (withComponentInputBinding). */
  readonly id = input.required<string>();

  protected readonly formatDate = formatDate;
  protected readonly formatDateTime = formatDateTime;
  protected readonly sexLabels = SEX_LABELS;
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly patient = signal<PatientResponse | null>(null);
  protected readonly representatives = signal<RepresentativeResponse[]>([]);
  private readonly representativesSection = viewChild(RepresentativesSectionComponent);
  /** Confirmación del formulario que abrió esta ficha. Vive solo en esta navegación, así que no se repite al recargar ni al volver. */
  protected readonly saved = signal((inject(Router).currentNavigation()?.extras.info as PatientSavedInfo | undefined)?.patientSaved ?? null);
  protected readonly deactivateOpen = signal(false);
  protected readonly actionError = signal<string | null>(null);
  protected readonly busy = signal(false);

  protected readonly perms = computed(() => {
    this.session.user();
    const has = (p: string) => this.session.hasPermission(p);
    return {
      write: has('patient:write'),
      newAppointment: has('appointment:read') && has('appointment:write'),
      deactivate: has('patient:deactivate'),
      privacyRead: has('privacy:read'),
      privacyWrite: has('privacy:write'),
      appointments: has('appointment:read'),
      clinicalRead: has('clinical:read'),
      documents: has('document:read') || has('document:issue'),
      finance: has('finance:read'),
    };
  });

  protected readonly reason = this.fb.nonNullable.control('', [
    Validators.required,
    Validators.minLength(5),
    Validators.maxLength(300),
  ]);

  /** Datos opcionales vacíos: se nombran en una línea en vez de ocupar una fila cada uno. */
  protected readonly missing = computed(() => {
    const p = this.patient();
    const empty = p
      ? [
          !p.sex && 'sexo',
          !p.secondaryPhone && 'teléfono secundario',
          !p.email && 'correo electrónico',
          !p.address && 'dirección',
          !p.city && 'ciudad',
        ].filter(Boolean)
      : [];
    return empty.join(', ').replace(/, ([^,]+)$/, ' y $1');
  });

  constructor() {
    // El historial puede pasar de una ficha a otra sin salir de esta pantalla: nada de la anterior debe quedar a la vista.
    effect(() => {
      this.id();
      untracked(() => this.load());
    });
  }

  /** El número completo está en los datos personales; en el encabezado basta el final para confirmar de quién se trata. */
  protected shortDocument({ documentType, documentNumber }: PatientResponse): string {
    return documentNumber.length > 5 ? `${documentType} terminado en ${documentNumber.slice(-3)}` : `${documentType} ${documentNumber}`;
  }

  protected addRepresentative(): void {
    this.representativesSection()?.openCreate();
  }

  protected load(): void {
    this.status.set('loading');
    this.patient.set(null);
    this.representatives.set([]);
    this.deactivateOpen.set(false);
    this.actionError.set(null);
    this.refresh(() => this.status.set('ready'));
  }

  /** Recarga la ficha sin volver al estado de carga (p. ej. tras cambiar representantes). */
  protected refresh(done?: () => void): void {
    const id = this.id();
    this.api.get(id).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (p) => {
        if (id !== this.id()) {
          return; // respuesta tardía de otra ficha
        }
        this.patient.set(p);
        done?.();
      },
      error: (e) => {
        if (id !== this.id()) {
          return;
        }
        this.loadError.set(errorMessage(e, 'No se pudo cargar el paciente.'));
        this.status.set('error');
      },
    });
  }

  protected openDeactivate(): void {
    this.saved.set(null); // la confirmación anterior ya no describe lo último que se hizo
    this.reason.reset('');
    this.actionError.set(null);
    this.deactivateOpen.set(true);
  }

  protected deactivate(): void {
    this.reason.markAsTouched();
    if (this.reason.invalid || this.busy()) {
      return;
    }
    this.busy.set(true);
    this.api.deactivate(this.id(), this.reason.value.trim()).pipe(whileOpen(this.destroyRef)).subscribe({
      next: (p) => {
        this.busy.set(false);
        this.patient.set(p);
        this.deactivateOpen.set(false);
      },
      error: (e) => {
        this.busy.set(false);
        this.actionError.set(errorMessage(e, 'No se pudo desactivar al paciente.'));
      },
    });
  }

  protected reactivate(): void {
    this.saved.set(null);
    this.actionError.set(null);
    this.busy.set(true);
    this.api.reactivate(this.id()).pipe(whileOpen(this.destroyRef)).subscribe({
      next: (p) => {
        this.busy.set(false);
        this.patient.set(p);
      },
      error: (e) => {
        this.busy.set(false);
        this.actionError.set(errorMessage(e, 'No se pudo reactivar al paciente.'));
      },
    });
  }
}
