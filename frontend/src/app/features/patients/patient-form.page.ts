import { ChangeDetectionStrategy, Component, OnInit, inject, input, signal } from '@angular/core';
import { AbstractControl, FormBuilder, ReactiveFormsModule, ValidationErrors, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';
import { errorMessage } from '../../shared/util/http-errors';
import { fullName } from '../../shared/util/format';
import { formatDate } from '../../shared/util/format';
import { DocumentType, DuplicateMatch, PatientRequest, SEX_LABELS, Sex } from './patient.models';
import { PatientsApi } from './patients-api.service';

const MIN_JUSTIFICATION = 10;

/** Al menos teléfono o correo (validación de UX; el backend la impone). */
function contactRequired(group: AbstractControl): ValidationErrors | null {
  const phone = (group.get('phone')?.value as string | null)?.trim();
  const email = (group.get('email')?.value as string | null)?.trim();
  return phone || email ? null : { contactRequired: true };
}

function notFuture(control: AbstractControl): ValidationErrors | null {
  const v = control.value as string;
  return v && v > new Date().toISOString().slice(0, 10) ? { future: true } : null;
}

/**
 * Alta/edición de paciente (S1, S2). En el alta consulta `GET /api/patients/duplicates` antes de crear:
 * si hay coincidencias las muestra y solo permite continuar con una justificación (>= 10 caracteres).
 * Ruta `pacientes/nuevo` (sin `id`) o `pacientes/:id/editar`.
 */
@Component({
  selector: 'app-patient-form-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, RouterLink, StateMessageComponent, StickyActionsComponent],
  templateUrl: './patient-form.page.html',
})
export class PatientFormPage implements OnInit {
  private readonly api = inject(PatientsApi);
  private readonly fb = inject(FormBuilder);
  private readonly router = inject(Router);

  /** Parámetro de ruta (withComponentInputBinding). */
  readonly id = input<string>();

  protected readonly sexOptions = Object.entries(SEX_LABELS) as [Sex, string][];
  protected readonly formatDate = formatDate;
  protected readonly fullName = fullName;
  protected readonly documentTypes = signal<DocumentType[]>([]);
  protected readonly loadState = signal<'loading' | 'ready' | 'error'>('ready');
  protected readonly loadError = signal('');
  protected readonly saving = signal(false);
  protected readonly submitError = signal<string | null>(null);
  protected readonly duplicates = signal<DuplicateMatch[] | null>(null);
  protected readonly justificationError = signal(false);
  protected readonly minJustification = MIN_JUSTIFICATION;

  protected readonly form = this.fb.group(
    {
      documentType: this.fb.nonNullable.control('', Validators.required),
      documentNumber: this.fb.nonNullable.control('', [Validators.required, Validators.maxLength(30)]),
      firstName: this.fb.nonNullable.control('', [Validators.required, Validators.maxLength(100)]),
      lastName: this.fb.nonNullable.control('', [Validators.required, Validators.maxLength(100)]),
      birthDate: this.fb.nonNullable.control('', [Validators.required, notFuture]),
      sex: this.fb.nonNullable.control<Sex | ''>(''),
      phone: this.fb.nonNullable.control('', Validators.maxLength(30)),
      secondaryPhone: this.fb.nonNullable.control('', Validators.maxLength(30)),
      email: this.fb.nonNullable.control('', [Validators.email, Validators.maxLength(254)]),
      address: this.fb.nonNullable.control('', Validators.maxLength(200)),
      city: this.fb.nonNullable.control('', Validators.maxLength(100)),
    },
    { validators: contactRequired },
  );
  protected readonly justification = this.fb.nonNullable.control('');

  protected get editing(): boolean {
    return !!this.id();
  }

  ngOnInit(): void {
    this.api.documentTypes().subscribe({
      next: (types) => this.documentTypes.set(types),
      error: (e) => this.submitError.set(errorMessage(e, 'No se pudieron cargar los tipos de documento.')),
    });
    const id = this.id();
    if (id) {
      this.loadState.set('loading');
      this.api.get(id).subscribe({
        next: (p) => {
          this.form.patchValue({
            documentType: p.documentType,
            documentNumber: p.documentNumber,
            firstName: p.firstName,
            lastName: p.lastName,
            birthDate: p.birthDate,
            sex: p.sex ?? '',
            phone: p.phone ?? '',
            secondaryPhone: p.secondaryPhone ?? '',
            email: p.email ?? '',
            address: p.address ?? '',
            city: p.city ?? '',
          });
          this.loadState.set('ready');
        },
        error: (e) => {
          this.loadError.set(errorMessage(e, 'No se pudo cargar el paciente.'));
          this.loadState.set('error');
        },
      });
    } else {
      // Si cambia algún dato de identificación, las coincidencias mostradas dejan de ser válidas.
      for (const name of ['documentType', 'documentNumber', 'firstName', 'lastName', 'birthDate'] as const) {
        this.form.controls[name].valueChanges.subscribe(() => this.duplicates.set(null));
      }
    }
  }

  protected reasonText(match: DuplicateMatch): string {
    return match.reason === 'DOCUMENT'
      ? 'Mismo tipo y número de documento'
      : 'Mismos nombres, apellidos y fecha de nacimiento';
  }

  protected fieldError(name: keyof typeof this.form.controls): string | null {
    const c = this.form.controls[name];
    if (!c.touched || c.valid) {
      return null;
    }
    if (c.hasError('required')) {
      return 'Este campo es obligatorio.';
    }
    if (c.hasError('email')) {
      return 'Ingresa un correo electrónico válido.';
    }
    if (c.hasError('future')) {
      return 'La fecha de nacimiento no puede ser futura.';
    }
    return 'El texto es demasiado largo.';
  }

  protected contactError(): boolean {
    return this.form.hasError('contactRequired') && (this.form.controls.phone.touched || this.form.controls.email.touched);
  }

  private body(): PatientRequest {
    const v = this.form.getRawValue();
    const opt = (s: string) => s.trim() || null;
    return {
      documentType: v.documentType,
      documentNumber: v.documentNumber.trim(),
      firstName: v.firstName.trim(),
      lastName: v.lastName.trim(),
      birthDate: v.birthDate,
      sex: v.sex === '' ? null : v.sex,
      phone: opt(v.phone),
      secondaryPhone: opt(v.secondaryPhone),
      email: opt(v.email),
      address: opt(v.address),
      city: opt(v.city),
    };
  }

  protected submit(): void {
    this.form.markAllAsTouched();
    this.submitError.set(null);
    if (this.form.invalid || this.saving()) {
      return;
    }
    const id = this.id();
    if (id) {
      this.saveWith(() => this.api.update(id, this.body()));
      return;
    }
    // Alta: con coincidencias ya mostradas, solo continúa con justificación válida.
    if (this.duplicates()?.length) {
      this.createWithJustification();
      return;
    }
    const b = this.body();
    this.saving.set(true);
    this.api
      .duplicates({
        documentType: b.documentType,
        documentNumber: b.documentNumber,
        firstName: b.firstName,
        lastName: b.lastName,
        birthDate: b.birthDate,
      })
      .subscribe({
        next: (res) => {
          if (res.matches.length > 0) {
            this.saving.set(false);
            this.duplicates.set(res.matches);
            return;
          }
          this.saveWith(() => this.api.create(b));
        },
        error: (e) => {
          this.saving.set(false);
          this.submitError.set(errorMessage(e, 'No se pudo verificar si el paciente ya existe.'));
        },
      });
  }

  protected createWithJustification(): void {
    const text = this.justification.value.trim();
    if (text.length < MIN_JUSTIFICATION) {
      this.justificationError.set(true);
      return;
    }
    this.justificationError.set(false);
    this.saveWith(() => this.api.create({ ...this.body(), duplicateJustification: text }));
  }

  private saveWith(call: () => ReturnType<PatientsApi['create']>): void {
    this.saving.set(true);
    call().subscribe({
      next: (p) => {
        this.saving.set(false);
        void this.router.navigate(['/pacientes', p.id]);
      },
      error: (e) => {
        this.saving.set(false);
        this.submitError.set(errorMessage(e, 'No se pudo guardar el paciente.'));
      },
    });
  }
}
