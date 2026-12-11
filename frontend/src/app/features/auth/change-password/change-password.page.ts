import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import {
  AbstractControl,
  FormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { Router } from '@angular/router';
import { SessionService } from '../../../core/auth/session.service';
import { errorMessage } from '../../../shared/util/http-errors';

/** La política de contraseña la define y valida el backend; aquí solo se muestran sus mensajes. */
function passwordsMatch(group: AbstractControl): ValidationErrors | null {
  const next = group.get('newPassword')?.value;
  const confirm = group.get('confirmPassword')?.value;
  return next && confirm && next !== confirm ? { mismatch: true } : null;
}

@Component({
  selector: 'app-change-password-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule],
  templateUrl: './change-password.page.html',
  styleUrl: './change-password.page.scss',
})
export class ChangePasswordPage {
  private readonly fb = inject(FormBuilder);
  private readonly session = inject(SessionService);
  private readonly router = inject(Router);

  protected readonly mustChange = this.session.mustChangePassword;
  protected readonly submitting = signal(false);
  protected readonly submitted = signal(false);
  protected readonly errorText = signal<string | null>(null);

  protected readonly form = this.fb.nonNullable.group(
    {
      currentPassword: ['', [Validators.required]],
      newPassword: ['', [Validators.required]],
      confirmPassword: ['', [Validators.required]],
    },
    { validators: passwordsMatch },
  );

  protected fieldError(name: 'currentPassword' | 'newPassword' | 'confirmPassword'): string | null {
    const c = this.form.controls[name];
    if (!(c.touched || this.submitted())) {
      return null;
    }
    if (c.hasError('required')) {
      return 'Este campo es obligatorio.';
    }
    if (name === 'confirmPassword' && this.form.hasError('mismatch')) {
      return 'Las contraseñas no coinciden.';
    }
    return null;
  }

  protected submit(): void {
    this.submitted.set(true);
    this.errorText.set(null);
    if (this.form.invalid || this.submitting()) {
      return;
    }
    const { currentPassword, newPassword } = this.form.getRawValue();
    if (currentPassword === newPassword) {
      this.errorText.set('La nueva contraseña debe ser distinta de la actual.');
      return;
    }
    this.submitting.set(true);
    this.session.changePassword({ currentPassword, newPassword }).subscribe({
      next: () => {
        this.submitting.set(false);
        void this.router.navigate(['/']);
      },
      error: (error: unknown) => {
        this.submitting.set(false);
        this.errorText.set(
          errorMessage(error, 'No se pudo cambiar la contraseña. Revisa los datos e inténtalo de nuevo.'),
        );
      },
    });
  }
}
