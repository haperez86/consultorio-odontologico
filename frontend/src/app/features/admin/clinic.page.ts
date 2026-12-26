import { ChangeDetectionStrategy, Component, OnInit, inject, signal, viewChild } from '@angular/core';
import { AbstractControl, FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';
import { UnsavedChangesComponent } from '../../shared/ui/unsaved-changes.component';
import { errorMessage } from '../../shared/util/http-errors';
import { ClinicSettings } from './admin.models';
import { AdminApi } from './admin-api.service';
import { ClinicHoursComponent } from './clinic-hours.component';

const requiredText = (c: AbstractControl<string>) => (c.value.trim() ? null : { required: true });

/**
 * Clinic data (RF-004), requires `clinic:update`. The update replaces the whole record, so the fields that are not
 * edited here (colors and time zone) are sent back as they were loaded.
 */
@Component({
  selector: 'app-clinic-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, RouterLink, StateMessageComponent, StickyActionsComponent, UnsavedChangesComponent, ClinicHoursComponent],
  template: `
    <div class="sn-page-head">
      <h1>Datos del consultorio</h1>
      <a class="sn-btn sn-btn--ghost" routerLink="/administracion/usuarios">Volver a usuarios</a>
    </div>

    @switch (status()) {
      @case ('loading') {
        <sn-state kind="loading" message="Cargando los datos del consultorio…" />
      }
      @case ('error') {
        <sn-state kind="error" [message]="loadError()" (retry)="load()" />
      }
      @default {
        @if (saved()) {
          <div class="sn-alert sn-alert--ok" role="status">Datos del consultorio guardados.</div>
        }
        @if (saveError(); as text) {
          <div class="sn-alert" role="alert">{{ text }}</div>
        }
        <form class="clinic" [formGroup]="form" (ngSubmit)="save()" novalidate>
          @for (f of fields; track f.name) {
            <div class="sn-field">
              <label [for]="f.id">{{ f.label }}</label>
              <input [id]="f.id" [type]="f.type" [formControlName]="f.name" [attr.maxlength]="f.max" [attr.autocomplete]="f.autocomplete" />
            </div>
          }
          @if (form.controls.displayName.touched && form.controls.displayName.invalid) {
            <p class="sn-error">El nombre del consultorio es obligatorio.</p>
          }
          <sn-sticky-actions>
            <button type="submit" class="sn-btn sn-btn--gold" [disabled]="saving()">{{ saving() ? 'Guardando…' : 'Guardar' }}</button>
          </sn-sticky-actions>
        </form>
        <sn-clinic-hours />
      }
    }
    <sn-unsaved-changes [changed]="changed" [saving]="saving()" message="Perderás los cambios que no guardaste." />
  `,
  styles: `.clinic { display: grid; gap: var(--sn-space-3); max-width: 40rem; }`,
})
export class ClinicPage implements OnInit {
  private readonly api = inject(AdminApi);
  private readonly fb = inject(FormBuilder).nonNullable;

  protected readonly fields = [
    { name: 'displayName', id: 'clinic-name', label: 'Nombre del consultorio', type: 'text', max: 150, autocomplete: 'organization' },
    { name: 'legalName', id: 'clinic-legal-name', label: 'Razón social', type: 'text', max: 200, autocomplete: 'off' },
    { name: 'tagline', id: 'clinic-tagline', label: 'Lema', type: 'text', max: 200, autocomplete: 'off' },
    { name: 'phone', id: 'clinic-phone', label: 'Teléfono', type: 'tel', max: 30, autocomplete: 'tel' },
    { name: 'email', id: 'clinic-email', label: 'Correo electrónico', type: 'email', max: 254, autocomplete: 'email' },
    { name: 'address', id: 'clinic-address', label: 'Dirección', type: 'text', max: 250, autocomplete: 'street-address' },
    { name: 'city', id: 'clinic-city', label: 'Ciudad', type: 'text', max: 100, autocomplete: 'address-level2' },
  ] as const;

  protected readonly form = this.fb.group({
    displayName: ['', [requiredText, Validators.maxLength(150)]],
    legalName: '',
    tagline: '',
    phone: '',
    email: '',
    address: '',
    city: '',
  });

  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly saving = signal(false);
  protected readonly saved = signal(false);
  protected readonly saveError = signal<string | null>(null);
  private current: ClinicSettings | null = null;

  private readonly hours = viewChild(ClinicHoursComponent);
  protected readonly changed = () => this.form.dirty || !!this.hours()?.dirty();

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.status.set('loading');
    this.api.clinic().subscribe({
      next: (clinic) => {
        this.show(clinic);
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudieron cargar los datos del consultorio.'));
        this.status.set('error');
      },
    });
  }

  protected save(): void {
    this.form.markAllAsTouched();
    const current = this.current;
    if (!current || this.form.invalid || this.saving()) return;
    const v = this.form.getRawValue();
    const optional = (value: string) => value.trim() || null;
    this.saving.set(true);
    this.saved.set(false);
    this.saveError.set(null);
    this.api
      .updateClinic({
        displayName: v.displayName.trim(),
        legalName: optional(v.legalName),
        tagline: optional(v.tagline),
        phone: optional(v.phone),
        email: optional(v.email),
        address: optional(v.address),
        city: optional(v.city),
        primaryColor: current.primaryColor,
        accentColor: current.accentColor,
        timezone: current.timezone,
      })
      .subscribe({
        next: (clinic) => {
          this.show(clinic);
          this.saving.set(false);
          this.saved.set(true);
        },
        error: (e) => {
          this.saving.set(false);
          this.saveError.set(errorMessage(e, 'No se pudieron guardar los datos del consultorio.'));
        },
      });
  }

  private show(clinic: ClinicSettings): void {
    this.current = clinic;
    this.form.reset({
      displayName: clinic.displayName,
      legalName: clinic.legalName ?? '',
      tagline: clinic.tagline ?? '',
      phone: clinic.phone ?? '',
      email: clinic.email ?? '',
      address: clinic.address ?? '',
      city: clinic.city ?? '',
    });
  }
}
