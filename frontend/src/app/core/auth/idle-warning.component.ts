import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { SessionService } from './session.service';
import { UserActivity } from './user-activity.service';

/** How long before the lock the user is warned. */
const WARN_MS = 30_000;

/**
 * Warns before the idle lock. Scrolling inside the embedded PDF viewer never reaches the application, so someone
 * reading a long document would otherwise be locked out without notice. It does not extend the session by itself:
 * only a real interaction does, and pressing the button is one.
 */
@Component({
  selector: 'sn-idle-warning',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (closing()) {
      <div class="warning" role="alert">
        <p>Tu sesión se bloqueará en unos segundos por falta de actividad.</p>
        <button type="button" class="sn-btn sn-btn--gold">Seguir aquí</button>
      </div>
    }
  `,
  styles: `
    .warning {
      position: fixed; z-index: 60; left: 50%; top: calc(env(safe-area-inset-top, 0px) + var(--sn-space-3)); transform: translateX(-50%);
      display: flex; flex-wrap: wrap; align-items: center; justify-content: center; gap: var(--sn-space-3);
      width: min(34rem, calc(100vw - 2rem)); padding: var(--sn-space-3) var(--sn-space-4); background: var(--sn-white); color: var(--sn-text);
      border: 2px solid var(--sn-gold); border-radius: var(--sn-radius-lg); box-shadow: var(--sn-shadow-md);
    }
    p { margin: 0; }
  `,
})
export class IdleWarningComponent {
  private readonly session = inject(SessionService);
  private readonly activity = inject(UserActivity);
  protected readonly closing = signal(false);

  constructor() {
    const timer = setInterval(() => {
      const left = this.activity.remaining();
      this.closing.set(!!this.session.user() && left > 0 && left <= WARN_MS);
    }, 1_000);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
  }
}
