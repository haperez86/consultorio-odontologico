import { ChangeDetectionStrategy, Component, computed, effect, inject, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterOutlet } from '@angular/router';
import { IdleWarningComponent } from './core/auth/idle-warning.component';
import { SessionLock } from './core/auth/session-lock.service';
import { SessionService } from './core/auth/session.service';
import { AppointmentCheck } from './features/agenda/appointment-check.service';

/**
 * Al cerrarse la sesión se desmonta toda la interfaz (menús, diálogos y contenido) sin esperar a que cargue el inicio
 * de sesión. Si no llega a cargar, por ejemplo sin conexión, queda este aviso y nunca los datos.
 */
@Component({
  selector: 'app-root',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterOutlet, IdleWarningComponent],
  template: `
    @if (lock.covered()) {
      <main class="cover">
        <h1>Sesión bloqueada</h1>
        <p>Se ocultó la información para protegerla.</p>
        <a class="sn-btn sn-btn--gold" href="/login">Iniciar sesión</a>
      </main>
    } @else {
      <router-outlet />
      <sn-idle-warning />
    }
  `,
  styles: `
    .cover {
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      gap: var(--sn-space-3);
      min-height: 100dvh;
      padding: var(--sn-space-4);
      text-align: center;
      color: var(--sn-white);
      background: var(--sn-logo-bg);
    }
    h1, p { margin: 0; }
  `,
})
export class App {
  protected readonly lock = inject(SessionLock);

  constructor() {
    // After reloading or signing in again, the appointments this user left unsettled come back from the server.
    const session = inject(SessionService);
    const checks = inject(AppointmentCheck);
    const userId = computed(() => (session.mustChangePassword() ? undefined : session.user()?.id));
    effect(() => {
      if (userId() && untracked(() => session.hasPermission('appointment:write'))) {
        untracked(() => checks.recover());
      }
    });
    inject(Router)
      .events.pipe(takeUntilDestroyed())
      .subscribe((e) => {
        if (e instanceof NavigationEnd && e.urlAfterRedirects.split(/[?#]/)[0] === '/login') {
          this.lock.uncover();
        }
      });
  }
}
