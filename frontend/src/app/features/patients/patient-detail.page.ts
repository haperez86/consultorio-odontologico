import { ChangeDetectionStrategy, Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { SessionService } from '../../core/auth/session.service';
import { SheetComponent } from '../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';
import { errorMessage } from '../../shared/util/http-errors';
import { formatDate, formatDateTime } from '../../shared/util/format';
import { ConsentSectionComponent } from './consent-section.component';
import { PatientAppointmentsSlot } from './patient-appointments.slot';
import { PatientResponse, RepresentativeResponse, SEX_LABELS } from './patient.models';
import { PatientsApi } from './patients-api.service';
import { PreferencesSectionComponent } from './preferences-section.component';
import { RepresentativesSectionComponent } from './representatives-section.component';

/**
 * Ficha del paciente (S1-S4). Secciones: datos, representantes, privacidad y comunicación, citas.
 * Cada bloque carga sus datos por separado y según permisos de UX (el backend autoriza).
 */
@Component({
  selector: 'app-patient-detail-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    ReactiveFormsModule,
    RouterLink,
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
})
export class PatientDetailPage implements OnInit {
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
  protected readonly deactivateOpen = signal(false);
  protected readonly actionError = signal<string | null>(null);
  protected readonly busy = signal(false);

  protected readonly perms = computed(() => {
    this.session.user();
    const has = (p: string) => this.session.hasPermission(p);
    return {
      write: has('patient:write'),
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

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.status.set('loading');
    this.refresh(() => this.status.set('ready'));
  }

  /** Recarga la ficha sin volver al estado de carga (p. ej. tras cambiar representantes). */
  protected refresh(done?: () => void): void {
    this.api.get(this.id()).subscribe({
      next: (p) => {
        this.patient.set(p);
        done?.();
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudo cargar el paciente.'));
        this.status.set('error');
      },
    });
  }

  protected openDeactivate(): void {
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
    this.api.deactivate(this.id(), this.reason.value.trim()).subscribe({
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
    this.actionError.set(null);
    this.busy.set(true);
    this.api.reactivate(this.id()).subscribe({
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
