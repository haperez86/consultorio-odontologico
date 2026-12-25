import { ChangeDetectionStrategy, Component, DestroyRef, ElementRef, Injector, OnInit, afterNextRender, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { AbstractControl, FormBuilder, ReactiveFormsModule, ValidationErrors, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';
import { UnsavedChangesComponent } from '../../shared/ui/unsaved-changes.component';
import { fullName } from '../../shared/util/format';
import { errorMessage, fieldErrors } from '../../shared/util/http-errors';
import { DocumentType, DuplicateMatch, PatientRequest, PatientSavedInfo, SEX_LABELS, Sex } from './patient.models';
import { PatientsApi } from './patients-api.service';

const MIN_JUSTIFICATION = 10;
const MAX_JUSTIFICATION = 500;
/** Mismas reglas que `Fields.java`: si cambian en el servidor, deben cambiar aquí. */
const PHONE = /^\+?[0-9][0-9 ()-]{5,28}[0-9]$/;
const DOCUMENT_NUMBER = /^[A-Za-z0-9][A-Za-z0-9 .-]*$/;
/** Edad máxima que acepta el servidor. */
const MAX_AGE = 120;

const text = (c: AbstractControl) => (c.value as string).trim();

function filled(control: AbstractControl): ValidationErrors | null {
  return text(control) ? null : { required: true };
}

function phoneFormat(control: AbstractControl): ValidationErrors | null {
  const v = text(control);
  if (!v || PHONE.test(v)) {
    return null;
  }
  return /^\+?[0-9 ()-]*$/.test(v) ? { phoneShape: true } : { phoneChars: true };
}

function documentFormat(control: AbstractControl): ValidationErrors | null {
  const v = text(control);
  if (!v || DOCUMENT_NUMBER.test(v)) {
    return null;
  }
  return /^[A-Za-z0-9 .-]*$/.test(v) ? { documentStart: true } : { documentChars: true };
}

/** Al menos teléfono o correo (validación de UX; el backend la impone). */
function contactRequired(group: AbstractControl): ValidationErrors | null {
  return text(group.get('phone')!) || text(group.get('email')!) ? null : { contactRequired: true };
}

function birthDateRange(control: AbstractControl): ValidationErrors | null {
  const v = control.value as string;
  const today = new Intl.DateTimeFormat('en-CA', { timeZone: 'America/Bogota' }).format(new Date());
  if (v && v > today) {
    return { future: true };
  }
  const age = Number(today.slice(0, 4)) - Number(v.slice(0, 4)) - (today.slice(5) < v.slice(5) ? 1 : 0);
  return v && age > MAX_AGE ? { tooOld: true } : null;
}

type FieldName = keyof PatientFormPage['form']['controls'];

/** Orden en pantalla, identificador del control y texto cuando falta un dato obligatorio. */
const FIELDS: { name: FieldName; id: string; missing?: string }[] = [
  { name: 'documentType', id: 'p-doctype', missing: 'Selecciona el tipo de documento.' },
  { name: 'documentNumber', id: 'p-docnum', missing: 'Escribe el número de documento.' },
  { name: 'firstName', id: 'p-first', missing: 'Escribe los nombres.' },
  { name: 'lastName', id: 'p-last', missing: 'Escribe los apellidos.' },
  { name: 'birthDate', id: 'p-birth', missing: 'Indica la fecha de nacimiento.' },
  { name: 'sex', id: 'p-sex' },
  { name: 'phone', id: 'p-phone' },
  { name: 'email', id: 'p-email' },
  { name: 'secondaryPhone', id: 'p-phone2' },
  { name: 'address', id: 'p-address' },
  { name: 'city', id: 'p-city' },
];

/**
 * Alta/edición de paciente (S1, S2). En el alta consulta `GET /api/patients/duplicates` antes de crear:
 * si hay coincidencias las muestra y solo permite continuar con una justificación (>= 10 caracteres).
 * Al guardar con errores, un resumen al inicio recibe el foco y lleva a cada campo.
 * Ruta `pacientes/nuevo` (sin `id`) o `pacientes/:id/editar`.
 */
@Component({
  selector: 'app-patient-form-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, RouterLink, StateMessageComponent, StickyActionsComponent, UnsavedChangesComponent],
  templateUrl: './patient-form.page.html',
  styleUrl: './patient-form.page.scss',
})
export class PatientFormPage implements OnInit {
  private readonly api = inject(PatientsApi);
  private readonly fb = inject(FormBuilder);
  private readonly router = inject(Router);
  private readonly injector = inject(Injector);
  private readonly destroyRef = inject(DestroyRef);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /** Parámetro de ruta (withComponentInputBinding). */
  readonly id = input<string>();

  protected readonly sexOptions = Object.entries(SEX_LABELS) as [Sex, string][];
  protected readonly fullName = fullName;
  protected readonly documentTypes = signal<DocumentType[]>([]);
  protected readonly typesError = signal('');
  protected readonly loadState = signal<'loading' | 'ready' | 'error'>('ready');
  protected readonly loadError = signal('');
  /** Nombre guardado del paciente en edición; no cambia mientras se escribe. */
  protected readonly patientName = signal('');
  protected readonly saving = signal(false);
  /** Ya se intentó guardar: desde entonces se muestra el resumen de errores mientras quede alguno. */
  protected readonly attempted = signal(false);
  protected readonly submitError = signal<string | null>(null);
  /** Coincidencias por revisar. Vacía si fue el servidor quien rechazó el documento al guardar. */
  protected readonly duplicates = signal<DuplicateMatch[] | null>(null);
  protected readonly justificationError = signal<string | null>(null);
  protected readonly minJustification = MIN_JUSTIFICATION;
  protected readonly maxJustification = MAX_JUSTIFICATION;

  readonly form = this.fb.nonNullable.group(
    {
      documentType: ['', filled],
      documentNumber: ['', [filled, Validators.maxLength(30), documentFormat]],
      firstName: ['', [filled, Validators.maxLength(100)]],
      lastName: ['', [filled, Validators.maxLength(100)]],
      birthDate: ['', [filled, birthDateRange]],
      sex: ['' as Sex | ''],
      phone: ['', phoneFormat],
      secondaryPhone: ['', phoneFormat],
      email: ['', [Validators.email, Validators.maxLength(254)]],
      address: ['', Validators.maxLength(250)],
      city: ['', Validators.maxLength(100)],
    },
    { validators: contactRequired },
  );
  protected readonly justification = this.fb.nonNullable.control('');
  /** Valores con los que se abrió el formulario; escribir algo y deshacerlo no cuenta como cambio. */
  private original = this.snapshot();

  protected readonly hasChanges = () => this.snapshot() !== this.original;

  protected get editing(): boolean {
    return !!this.id();
  }

  ngOnInit(): void {
    // Si cambia algún dato de identificación, las coincidencias mostradas dejan de ser válidas.
    for (const name of ['documentType', 'documentNumber', 'firstName', 'lastName', 'birthDate'] as const) {
      this.form.controls[name].valueChanges.subscribe(() => this.duplicates.set(null));
    }
    this.loadDocumentTypes();
    this.loadPatient();
  }

  protected loadDocumentTypes(): void {
    this.typesError.set('');
    this.api.documentTypes().subscribe({
      next: (types) => this.documentTypes.set(types),
      error: (e) => this.typesError.set(errorMessage(e, 'No se pudieron cargar los tipos de documento.')),
    });
  }

  protected loadPatient(): void {
    const id = this.id();
    if (!id) {
      return;
    }
    this.loadState.set('loading');
    this.api.get(id).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (p) => {
        this.form.setValue({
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
        this.original = this.snapshot();
        this.patientName.set(fullName(p));
        this.loadState.set('ready');
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudo cargar el paciente.'));
        this.loadState.set('error');
      },
    });
  }

  protected reasonText(match: DuplicateMatch): string {
    return match.reason === 'DOCUMENT'
      ? 'Mismo tipo y número de documento'
      : 'Mismos nombres, apellidos y fecha de nacimiento';
  }

  /** Solo el final del documento de otro paciente: basta para distinguirlo sin mostrarlo completo. */
  protected maskedDocument(match: DuplicateMatch): string {
    const { documentType, documentNumber } = match.patient;
    return documentNumber.length > 5 ? `${documentType} terminado en ${documentNumber.slice(-3)}` : documentType;
  }

  protected fieldError(name: FieldName): string | null {
    return this.form.controls[name].touched ? this.message(name) : null;
  }

  /** Falta un medio de contacto. Se avisa al pasar por los dos campos, no al salir del primero. */
  protected contactError(): boolean {
    const { phone, email } = this.form.controls;
    return this.form.hasError('contactRequired') && phone.touched && email.touched;
  }

  protected problems(): { id: string; message: string }[] {
    return FIELDS.flatMap(({ name, id }) => {
      const message = this.message(name);
      return message ? [{ id, message }] : [];
    });
  }

  private message(name: FieldName): string | null {
    const c = this.form.controls[name];
    if (c.hasError('server')) {
      return c.getError('server') as string;
    }
    if (c.hasError('required')) {
      return FIELDS.find((f) => f.name === name)!.missing!;
    }
    if (c.hasError('maxlength')) {
      return `${this.label(name)}: máximo ${c.getError('maxlength').requiredLength} caracteres.`;
    }
    if (c.hasError('documentChars')) {
      return 'El documento solo admite letras sin tilde, números, espacios, puntos y guiones.';
    }
    if (c.hasError('documentStart')) {
      return 'El documento debe empezar con una letra o un número.';
    }
    if (c.hasError('phoneChars')) {
      return `${this.label(name)}: usa solo números, espacios, guiones y paréntesis. Puede empezar con +.`;
    }
    if (c.hasError('phoneShape')) {
      return `${this.label(name)}: escribe entre 7 y 30 caracteres, con un número al principio y al final.`;
    }
    if (c.hasError('email')) {
      return 'Escribe un correo válido, por ejemplo nombre@correo.com.';
    }
    if (c.hasError('future')) {
      return 'La fecha de nacimiento no puede ser futura.';
    }
    if (c.hasError('tooOld')) {
      return `Revisa el año de nacimiento: la edad no puede superar ${MAX_AGE} años.`;
    }
    return name === 'phone' && this.form.hasError('contactRequired') ? 'Falta un teléfono o un correo electrónico.' : null;
  }

  private label(name: FieldName): string {
    const labels: Partial<Record<FieldName, string>> = {
      documentNumber: 'Número de documento',
      firstName: 'Nombres',
      lastName: 'Apellidos',
      phone: 'Teléfono',
      secondaryPhone: 'Teléfono secundario',
      email: 'Correo electrónico',
      address: 'Dirección',
      city: 'Ciudad',
    };
    return labels[name] ?? '';
  }

  private snapshot(): string {
    return JSON.stringify(this.form.getRawValue());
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
    if (this.saving()) {
      return;
    }
    this.form.markAllAsTouched();
    this.attempted.set(true);
    this.submitError.set(null);
    if (this.form.invalid) {
      this.reveal('.summary');
      return;
    }
    if (this.duplicates()) {
      this.saveWithJustification();
      return;
    }
    if (this.editing) {
      this.save(this.body());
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
            this.askAboutDuplicates(res.matches);
            return;
          }
          this.save(b);
        },
        error: (e) => {
          this.saving.set(false);
          this.showFailure(e, 'No se pudo verificar si el paciente ya existe.');
        },
      });
  }

  private saveWithJustification(): void {
    // El servidor no admite saltos de línea en la justificación.
    const reason = this.justification.value.trim().replace(/\s+/g, ' ');
    if (reason.length < MIN_JUSTIFICATION) {
      this.justificationError.set(`Escribe una justificación de al menos ${MIN_JUSTIFICATION} caracteres.`);
      this.goTo('p-justification');
      return;
    }
    this.justificationError.set(null);
    this.save({ ...this.body(), duplicateJustification: reason });
  }

  private save(body: PatientRequest): void {
    const id = this.id();
    this.saving.set(true);
    (id ? this.api.update(id, body) : this.api.create(body)).subscribe({
      next: (p) => {
        this.saving.set(false);
        if (this.destroyRef.destroyed) {
          return; // el usuario decidió salir mientras se guardaba: no se le trae de vuelta
        }
        this.original = this.snapshot();
        // `info` solo existe durante esta navegación: ni recargar ni volver repiten la confirmación.
        void this.router.navigate(['/pacientes', p.id], { info: { patientSaved: id ? 'updated' : 'created' } satisfies PatientSavedInfo });
      },
      error: (e) => {
        this.saving.set(false);
        if (e?.status === 409) {
          this.askAboutDuplicates([]);
        } else {
          this.showFailure(e, 'No se pudo guardar el paciente.');
        }
      },
    });
  }

  private askAboutDuplicates(matches: DuplicateMatch[]): void {
    this.justificationError.set(null);
    this.duplicates.set(matches);
    this.reveal('.duplicate');
  }

  /** Lleva cada error del servidor a su campo; lo que no corresponde a ninguno se muestra como aviso general. */
  private showFailure(error: unknown, fallback: string): void {
    const { duplicateJustification, ...errors } = fieldErrors(error);
    const other: string[] = [];
    for (const [name, message] of Object.entries(errors)) {
      const control = this.form.get(name);
      if (control) {
        control.setErrors({ server: message });
      } else {
        other.push(message);
      }
    }
    if (duplicateJustification && this.duplicates()) {
      this.justificationError.set(duplicateJustification);
      if (Object.keys(errors).length === 0) {
        this.goTo('p-justification');
        return;
      }
    }
    if (other.length > 0) {
      this.submitError.set(other.join(' '));
    } else if (Object.keys(errors).length === 0) {
      this.submitError.set(errorMessage(error, fallback));
    }
    this.reveal('.summary');
  }

  protected goTo(id: string): void {
    this.reveal(`#${id}`, 'center');
  }

  protected reviewDuplicate(): void {
    this.reveal('.duplicate');
  }

  /** Enfoca y muestra un elemento que puede estar por pintarse. */
  private reveal(selector: string, block: ScrollLogicalPosition = 'start'): void {
    afterNextRender(
      () => {
        const target = this.host.nativeElement.querySelector<HTMLElement>(selector);
        target?.focus({ preventScroll: true });
        target?.scrollIntoView?.({ block });
      },
      { injector: this.injector },
    );
  }
}
