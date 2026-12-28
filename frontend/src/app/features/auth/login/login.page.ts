import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { SessionLock } from '../../../core/auth/session-lock.service';
import { SessionService } from '../../../core/auth/session.service';
import { BrandComponent } from '../../../shared/ui/brand.component';
import { BrandingService } from '../../../core/branding/branding.service';
import { NoticeComponent } from '../../../shared/ui/notice.component';
import { errorMessage, safeReturnUrl } from '../../../shared/util/http-errors';

@Component({
  selector: 'app-login-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, RouterLink, BrandComponent, NoticeComponent],
  styleUrl: './login.page.scss',
  templateUrl: './login.page.html',
})
export class LoginPage implements OnInit {
  private readonly fb = inject(FormBuilder);
  private readonly session = inject(SessionService);
  private readonly lock = inject(SessionLock);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly brandingService = inject(BrandingService);

  /** Se fija al abrir: al entrar correctamente el motivo desaparece y la pantalla no debe cambiar. */
  protected readonly closedBy = this.lock.reason();
  protected readonly branding = this.brandingService.branding;
  protected readonly submitting = signal(false);
  protected readonly errorText = signal<string | null>(null);
  protected readonly submitted = signal(false);

  protected readonly form = this.fb.nonNullable.group({
    email: ['', [Validators.required, Validators.email]],
    password: ['', [Validators.required]],
  });

  ngOnInit(): void {
    this.brandingService.load();
  }

  protected showError(control: 'email' | 'password'): string | null {
    const c = this.form.controls[control];
    if (!(c.touched || this.submitted()) || c.valid) {
      return null;
    }
    if (c.hasError('required')) {
      return control === 'email' ? 'Ingresa tu correo electrónico.' : 'Ingresa tu contraseña.';
    }
    return 'Ingresa un correo electrónico válido.';
  }

  protected submit(): void {
    this.submitted.set(true);
    this.errorText.set(null);
    if (this.form.invalid || this.submitting()) {
      return;
    }
    this.submitting.set(true);
    const { email, password } = this.form.getRawValue();
    this.session.login({ email: email.trim(), password }).subscribe({
      next: (user) => {
        this.submitting.set(false);
        if (user.mustChangePassword) {
          void this.router.navigate(['/cambiar-contrasena']);
          return;
        }
        const target = safeReturnUrl(this.route.snapshot.queryParamMap.get('returnUrl') ?? this.lock.takeReturnUrl(user));
        void this.router.navigateByUrl(target);
      },
      error: (error: unknown) => {
        this.submitting.set(false);
        this.form.controls.password.reset('');
        this.errorText.set(this.loginError(error));
      },
    });
  }

  private loginError(error: unknown): string {
    const status = (error as { status?: number })?.status;
    if (status === 401) {
      return 'Correo o contraseña incorrectos.';
    }
    return errorMessage(error, 'No se pudo iniciar sesión. Inténtalo de nuevo.');
  }
}
