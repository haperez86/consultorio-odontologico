import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { whileOpen } from '../../core/navigation/while-open';
import { AbstractControl, FormBuilder, ReactiveFormsModule, ValidationErrors, Validators } from '@angular/forms';
import { SheetComponent } from '../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';
import { errorMessage } from '../../shared/util/http-errors';
import { formatDate } from '../../shared/util/format';
import { DocumentType, RepresentativeRequest, RepresentativeResponse } from './patient.models';
import { PatientsApi } from './patients-api.service';

function contactRequired(group: AbstractControl): ValidationErrors | null {
  const phone = (group.get('phone')?.value as string).trim();
  const email = (group.get('email')?.value as string).trim();
  return phone || email ? null : { contactRequired: true };
}

function validityOrder(group: AbstractControl): ValidationErrors | null {
  const from = group.get('validFrom')?.value as string;
  const until = group.get('validUntil')?.value as string;
  return from && until && until < from ? { validityOrder: true } : null;
}

/**
 * Representantes y acudientes de un paciente (S3). Emite `changed` tras guardar/activar/desactivar
 * para que la ficha refresque el aviso "menor sin representante".
 * Uso: `<app-representatives-section [patientId]="id" [canWrite]="..." (changed)="reload()" />`.
 */
@Component({
  selector: 'app-representatives-section',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent],
  template: `
    <section class="section" aria-labelledby="reps-title">
      <div class="sn-page-head">
        <h3 id="reps-title">Representantes</h3>
        @if (canWrite()) {
          <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" (click)="openCreate()">Agregar<span class="sn-visually-hidden"> representante</span></button>
        }
      </div>
      @if (actionError(); as text) {
        <div class="sn-alert" role="alert">{{ text }}</div>
      }
      @switch (status()) {
        @case ('loading') { <sn-state kind="loading" message="Cargando representantes…" /> }
        @case ('error') { <sn-state kind="error" [message]="loadError()" (retry)="load()" /> }
        @default {
          @if (items().length === 0) {
            <p class="sn-hint">No hay representantes registrados.</p>
          } @else {
            <ul class="reps">
              @for (r of items(); track r.id) {
                <li>
                  <p class="now">
                    <strong>{{ r.fullName }}</strong>
                    <sn-status-badge [label]="r.active ? 'Vigente' : 'Inactivo'" [tone]="r.active ? 'ok' : 'muted'" />
                  </p>
                  <p>{{ r.relationship }} · {{ r.documentType }} {{ r.documentNumber }}</p>
                  @if (r.phone) {
                    <p>Tel.: <a class="phone" [href]="'tel:' + r.phone" [attr.aria-label]="'Llamar a ' + r.fullName + ': ' + r.phone">{{ r.phone }}</a></p>
                  }
                  @if (r.email) { <p>{{ r.email }}</p> }
                  @if (r.validFrom || r.validUntil) {
                    <p class="sn-hint">Vigencia: {{ formatDate(r.validFrom) }} a {{ r.validUntil ? formatDate(r.validUntil) : 'sin fecha de fin' }}</p>
                  }
                  @if (canWrite()) {
                    <div class="actions">
                      <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" (click)="openEdit(r)">Editar<span class="sn-visually-hidden"> a {{ r.fullName }}</span></button>
                      <button type="button" class="sn-btn sn-btn--ghost sn-btn--sm" (click)="toggle(r)">
                        {{ r.active ? 'Desactivar' : 'Activar' }}<span class="sn-visually-hidden"> a {{ r.fullName }}</span>
                      </button>
                    </div>
                  }
                </li>
              }
            </ul>
          }
        }
      }
    </section>

    @if (formOpen()) {
      <sn-sheet [heading]="editing() ? 'Editar representante' : 'Nuevo representante'" (closed)="formOpen.set(false)">
        @if (formError(); as text) {
          <div class="sn-alert" role="alert">{{ text }}</div>
        }
        <form [formGroup]="form" (ngSubmit)="save()" novalidate>
          <div class="sn-form-grid">
            <div class="sn-field sn-field--wide">
              <label for="r-name">Nombre completo</label>
              <input id="r-name" type="text" autocomplete="off" formControlName="fullName"
                [attr.aria-invalid]="invalid('fullName') ? 'true' : null" />
              @if (invalid('fullName')) { <p class="sn-error">Este campo es obligatorio.</p> }
            </div>
            <div class="sn-field">
              <label for="r-doctype">Tipo de documento</label>
              <select id="r-doctype" formControlName="documentType" [attr.aria-invalid]="invalid('documentType') ? 'true' : null">
                <option value="">Selecciona…</option>
                @for (t of documentTypes(); track t.code) { <option [value]="t.code">{{ t.name }}</option> }
              </select>
              @if (invalid('documentType')) { <p class="sn-error">Este campo es obligatorio.</p> }
            </div>
            <div class="sn-field">
              <label for="r-docnum">Número de documento</label>
              <input id="r-docnum" type="text" autocomplete="off" formControlName="documentNumber"
                [attr.aria-invalid]="invalid('documentNumber') ? 'true' : null" />
              @if (invalid('documentNumber')) { <p class="sn-error">Este campo es obligatorio.</p> }
            </div>
            <div class="sn-field sn-field--wide">
              <label for="r-rel">Parentesco</label>
              <input id="r-rel" type="text" autocomplete="off" maxlength="60" formControlName="relationship"
                [attr.aria-invalid]="invalid('relationship') ? 'true' : null" />
              @if (invalid('relationship')) { <p class="sn-error">Este campo es obligatorio.</p> }
            </div>
            <div class="sn-field">
              <label for="r-phone">Teléfono</label>
              <input id="r-phone" type="tel" inputmode="tel" autocomplete="off" formControlName="phone" />
            </div>
            <div class="sn-field">
              <label for="r-email">Correo electrónico</label>
              <input id="r-email" type="email" inputmode="email" autocomplete="off" formControlName="email"
                [attr.aria-invalid]="invalid('email') ? 'true' : null" />
              @if (invalid('email')) { <p class="sn-error">Ingresa un correo electrónico válido.</p> }
            </div>
            @if (form.hasError('contactRequired') && form.touched) {
              <p class="sn-error sn-field--wide" role="alert">Indica al menos un teléfono o un correo electrónico.</p>
            }
            <div class="sn-field sn-field--wide">
              <label for="r-address">Dirección (opcional)</label>
              <input id="r-address" type="text" autocomplete="off" formControlName="address" />
            </div>
            <div class="sn-field">
              <label for="r-from">Vigente desde (opcional)</label>
              <input id="r-from" type="date" formControlName="validFrom" />
            </div>
            <div class="sn-field">
              <label for="r-until">Vigente hasta (opcional)</label>
              <input id="r-until" type="date" formControlName="validUntil" />
            </div>
            @if (form.hasError('validityOrder')) {
              <p class="sn-error sn-field--wide" role="alert">La fecha final no puede ser anterior a la inicial.</p>
            }
          </div>
          <sn-sticky-actions [inline]="true">
            <button type="button" class="sn-btn sn-btn--ghost" (click)="formOpen.set(false)">Cancelar</button>
            <button type="submit" class="sn-btn sn-btn--gold" [disabled]="saving()">{{ saving() ? 'Guardando…' : 'Guardar' }}</button>
          </sn-sticky-actions>
        </form>
      </sn-sheet>
    }
  `,
  styleUrl: './patient-section.scss',
  styles: `
    .reps { margin: 0; padding: 0; list-style: none; }
    .reps li { padding-block: var(--sn-space-2); overflow-wrap: anywhere; }
    .reps li + li { border-top: 1px solid var(--sn-border); }
    .phone { display: inline-flex; align-items: center; min-height: 44px; font-weight: 600; color: var(--sn-gold-dark); }
    .actions { display: flex; flex-wrap: wrap; gap: var(--sn-space-2); margin-top: var(--sn-space-1); }
  `,
})
export class RepresentativesSectionComponent implements OnInit {
  private readonly destroyRef = inject(DestroyRef);
  private readonly api = inject(PatientsApi);
  private readonly fb = inject(FormBuilder);

  readonly patientId = input.required<string>();
  readonly canWrite = input(false);
  readonly changed = output<void>();
  /** Lista actual para otras secciones (p. ej. el consentimiento dado por un representante). */
  readonly loaded = output<RepresentativeResponse[]>();

  protected readonly formatDate = formatDate;
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly items = signal<RepresentativeResponse[]>([]);
  protected readonly documentTypes = signal<DocumentType[]>([]);
  protected readonly formOpen = signal(false);
  protected readonly editing = signal<RepresentativeResponse | null>(null);
  protected readonly saving = signal(false);
  protected readonly formError = signal<string | null>(null);
  protected readonly actionError = signal<string | null>(null);

  protected readonly form = this.fb.nonNullable.group(
    {
      fullName: ['', [Validators.required, Validators.maxLength(150)]],
      documentType: ['', Validators.required],
      documentNumber: ['', [Validators.required, Validators.maxLength(30)]],
      relationship: ['', [Validators.required, Validators.maxLength(60)]],
      phone: ['', Validators.maxLength(30)],
      email: ['', [Validators.email, Validators.maxLength(254)]],
      address: ['', Validators.maxLength(200)],
      validFrom: [''],
      validUntil: [''],
    },
    { validators: [contactRequired, validityOrder] },
  );

  ngOnInit(): void {
    this.load();
    if (this.canWrite()) {
      this.api.documentTypes().subscribe({ next: (t) => this.documentTypes.set(t) });
    }
  }

  protected invalid(name: keyof typeof this.form.controls): boolean {
    const c = this.form.controls[name];
    return c.touched && c.invalid;
  }

  protected load(): void {
    this.status.set('loading');
    this.api.representatives(this.patientId()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (list) => {
        this.items.set(list);
        this.status.set('ready');
        this.loaded.emit(list);
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudieron cargar los representantes.'));
        this.status.set('error');
      },
    });
  }

  /** También la abre la ficha desde el aviso «menor sin representante». */
  openCreate(): void {
    this.editing.set(null);
    this.form.reset();
    this.formError.set(null);
    this.formOpen.set(true);
  }

  protected openEdit(r: RepresentativeResponse): void {
    this.editing.set(r);
    this.form.reset({
      fullName: r.fullName,
      documentType: r.documentType,
      documentNumber: r.documentNumber,
      relationship: r.relationship,
      phone: r.phone ?? '',
      email: r.email ?? '',
      address: r.address ?? '',
      validFrom: r.validFrom ?? '',
      validUntil: r.validUntil ?? '',
    });
    this.formError.set(null);
    this.formOpen.set(true);
  }

  protected save(): void {
    this.form.markAllAsTouched();
    if (this.form.invalid || this.saving()) {
      return;
    }
    const v = this.form.getRawValue();
    const opt = (s: string) => s.trim() || null;
    const body: RepresentativeRequest = {
      fullName: v.fullName.trim(),
      documentType: v.documentType,
      documentNumber: v.documentNumber.trim(),
      relationship: v.relationship.trim(),
      phone: opt(v.phone),
      email: opt(v.email),
      address: opt(v.address),
      validFrom: opt(v.validFrom),
      validUntil: opt(v.validUntil),
    };
    const current = this.editing();
    this.saving.set(true);
    this.formError.set(null);
    const call = current
      ? this.api.updateRepresentative(this.patientId(), current.id, body)
      : this.api.createRepresentative(this.patientId(), body);
    call.pipe(whileOpen(this.destroyRef)).subscribe({
      next: () => {
        this.saving.set(false);
        this.formOpen.set(false);
        this.load();
        this.changed.emit();
      },
      error: (e) => {
        this.saving.set(false);
        this.formError.set(errorMessage(e, 'No se pudo guardar el representante.'));
      },
    });
  }

  protected toggle(r: RepresentativeResponse): void {
    this.actionError.set(null);
    this.api.setRepresentativeActive(this.patientId(), r.id, !r.active).pipe(whileOpen(this.destroyRef)).subscribe({
      next: () => {
        this.load();
        this.changed.emit();
      },
      error: (e) => this.actionError.set(errorMessage(e, 'No se pudo cambiar el estado del representante.')),
    });
  }
}
