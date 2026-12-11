import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { roleLabel } from '../../../core/auth/auth.models';
import { SessionService } from '../../../core/auth/session.service';
import { BrandingService } from '../../../core/branding/branding.service';

/** Panel inicial de F0: sin módulos clínicos. */
@Component({
  selector: 'app-home-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="sn-card" aria-labelledby="home-title">
      <h1 id="home-title">Hola, {{ user()?.displayName }}</h1>
      <p>Rol: <strong>{{ roles() }}</strong></p>
      @if (branding(); as b) {
        <p>Consultorio: <strong>{{ b.clinicName }}</strong></p>
      }
      <p class="note">Los módulos del consultorio estarán disponibles en próximas fases.</p>
    </section>
  `,
  styles: `
    .note {
      color: var(--sn-text-muted);
      margin-bottom: 0;
    }
  `,
})
export class HomePage {
  private readonly session = inject(SessionService);
  protected readonly user = this.session.user;
  protected readonly branding = inject(BrandingService).branding;
  protected readonly roles = computed(() => (this.user()?.roles ?? []).map(roleLabel).join(', '));
}
