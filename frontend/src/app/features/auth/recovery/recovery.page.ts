import { HttpClient } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { BrandComponent } from '../../../shared/ui/brand.component';
import { errorMessage } from '../../../shared/util/http-errors';

const API = '/api/auth/password-reset';

/**
 * Forgotten password, public. Without a fragment it asks for the e-mail; the link received by e-mail carries the token in
 * the fragment, which never travels to the server or the referrer and is removed from the address bar at once.
 */
@Component({
  selector: 'app-recovery-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, RouterLink, BrandComponent],
  templateUrl: './recovery.page.html',
  styleUrl: '../login/login.page.scss',
})
export class RecoveryPage implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly fb = inject(FormBuilder);
  private readonly destroyRef = inject(DestroyRef);
  private token = '';

  protected readonly step = signal<'loading' | 'unavailable' | 'request' | 'requested' | 'reset' | 'done'>('loading');
  protected readonly sending = signal(false);
  protected readonly errorText = signal<string | null>(null);
  protected readonly requestForm = this.fb.nonNullable.group({ email: ['', [Validators.required, Validators.email]] });
  protected readonly resetForm = this.fb.nonNullable.group({
    password: ['', Validators.required],
    repeat: ['', Validators.required],
  });

  ngOnInit(): void {
    this.token = window.location.hash.slice(1);
    if (this.token) {
      window.history.replaceState(window.history.state, '', window.location.pathname);
    }
    this.http
      .get<{ available: boolean }>(API)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: ({ available }) => this.step.set(!available ? 'unavailable' : this.token ? 'reset' : 'request'),
        error: () => this.step.set('unavailable'),
      });
  }

  protected sendRequest(): void {
    if (this.requestForm.invalid) {
      this.errorText.set('Escribe un correo válido.');
      return;
    }
    const email = this.requestForm.getRawValue().email.trim();
    this.send(this.http.post(`${API}/request`, { email }), 'requested', 'No se pudo enviar la solicitud.');
  }

  protected saveNewPassword(): void {
    const { password, repeat } = this.resetForm.getRawValue();
    if (!password || password !== repeat) {
      this.errorText.set('Las dos contraseñas deben coincidir.');
      return;
    }
    this.send(this.http.post(`${API}/confirm`, { token: this.token, newPassword: password }), 'done', 'No se pudo cambiar la contraseña.');
  }

  private send(call: Observable<unknown>, next: 'requested' | 'done', failure: string): void {
    if (this.sending()) {
      return;
    }
    this.sending.set(true);
    this.errorText.set(null);
    call.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => {
        this.sending.set(false);
        this.step.set(next);
      },
      error: (e) => {
        this.sending.set(false);
        this.errorText.set(errorMessage(e, failure));
      },
    });
  }
}
