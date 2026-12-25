import { ChangeDetectionStrategy, Component, DestroyRef, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { Subscription } from 'rxjs';
import { SessionService } from '../../../core/auth/session.service';
import { fullName, shortDocument } from '../../../shared/util/format';
import { PatientResponse } from '../../patients/patient.models';
import { PatientsApi } from '../../patients/patients-api.service';

/**
 * De quién son los documentos: nombre, final del documento de identidad y edad. Va en el encabezado de cada pantalla.
 * `patient` evita la consulta cuando la pantalla ya tiene la ficha; `fallbackName` es el nombre que consta en el documento.
 */
@Component({
  selector: 'app-document-patient',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (person(); as p) {
      <p><span class="sn-visually-hidden">Paciente: </span><strong>{{ name(p) }}</strong><span class="more"> · {{ identity(p) }} · {{ p.age }} {{ p.age === 1 ? 'año' : 'años' }}</span></p>
    } @else if (loading()) {
      <p class="more" aria-busy="true">Cargando paciente…</p>
    } @else if (fallbackName(); as text) {
      <p><span class="sn-visually-hidden">Paciente: </span><strong>{{ text }}</strong></p>
    } @else {
      <p class="missing">
        No se pudo identificar al paciente.
        @if (canRead()) { <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" (click)="load()">Reintentar</button> }
      </p>
    }
  `,
  styles: `
    :host { display: block; min-width: 0; }
    p { margin: 0; overflow-wrap: anywhere; }
    .more { font-size: var(--sn-fs-md); color: var(--sn-text-muted); }
    .missing { color: var(--sn-danger); }
    .missing .sn-btn { min-height: 44px; }
  `,
})
export class DocumentPatientComponent {
  private readonly api = inject(PatientsApi);
  private readonly session = inject(SessionService);

  readonly patientId = input.required<string>();
  readonly patient = input<PatientResponse | null>(null);
  readonly fallbackName = input<string | null>(null);

  private readonly loaded = signal<PatientResponse | null>(null);
  protected readonly loading = signal(false);
  protected readonly person = computed(() => this.patient() ?? this.loaded());
  protected readonly canRead = computed(() => {
    this.session.user();
    return this.session.hasPermission('patient:read');
  });
  private request?: Subscription;

  protected readonly name = fullName;

  constructor() {
    effect(() => {
      this.patientId();
      untracked(() => this.load());
    });
    inject(DestroyRef).onDestroy(() => this.request?.unsubscribe());
  }

  protected identity(p: PatientResponse): string {
    return shortDocument(p.documentType, p.documentNumber);
  }

  /** Al cambiar de paciente se retira el anterior y se descarta su respuesta: nunca debe verse el nombre de otra persona. */
  protected load(): void {
    this.request?.unsubscribe();
    this.loaded.set(null);
    if (this.patient() || !this.canRead()) {
      this.loading.set(false);
      return;
    }
    this.loading.set(true);
    this.request = this.api.get(this.patientId()).subscribe({
      next: (p) => {
        this.loaded.set(p);
        this.loading.set(false);
      },
      error: () => this.loading.set(false),
    });
  }
}
