import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { roleLabel } from '../../core/auth/auth.models';
import { IconComponent } from '../../shared/ui/icon.component';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { errorMessage } from '../../shared/util/http-errors';
import { AdminApi } from './admin-api.service';
import { RoleDefinition } from './admin.models';

/** Read-only view of roles and their permissions (`role:read`). Permissions are defined by the backend, never edited here. */
@Component({
  selector: 'app-roles-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [IconComponent, RouterLink, StateMessageComponent],
  template: `
    <a class="back sn-link" routerLink="/administracion/usuarios"><sn-icon name="arrow-left" /> Volver a Usuarios</a>
    <h1>Roles y permisos</h1>
    <p class="sn-hint">Consulta de lo que puede hacer cada rol. Los permisos los define el sistema y no se editan aquí.</p>

    @switch (status()) {
      @case ('loading') {
        <sn-state kind="loading" message="Cargando roles…" />
      }
      @case ('error') {
        <sn-state kind="error" [message]="loadError()" (retry)="load()" />
      }
      @default {
        <ul class="list">
          @for (r of roles(); track r.code) {
            <li class="card">
              <h2>{{ roleLabel(r.code) }}</h2>
              <p class="sn-hint">{{ r.description }}</p>
              <details>
                <summary>{{ r.permissions.length }} permisos</summary>
                <ul class="perms">
                  @for (p of r.permissions; track p) {
                    <li><code>{{ p }}</code></li>
                  }
                </ul>
              </details>
            </li>
          }
        </ul>
      }
    }
  `,
  styles: `
    :host { display: block; }
    .back { display: inline-block; margin-bottom: var(--sn-space-3); }
    .list { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--sn-space-3); }
    .card { padding: var(--sn-space-4); background: var(--sn-surface); border: 1px solid var(--sn-border); border-radius: var(--sn-radius); }
    .card h2 { margin: 0 0 var(--sn-space-1); }
    summary { cursor: pointer; min-height: 2.75rem; display: flex; align-items: center; font-weight: 600; }
    .perms { display: flex; flex-wrap: wrap; gap: var(--sn-space-2); list-style: none; margin: 0; padding: 0; }
    .perms code { overflow-wrap: anywhere; }
  `,
})
export class RolesPage implements OnInit {
  private readonly api = inject(AdminApi);
  protected readonly roleLabel = roleLabel;
  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly roles = signal<RoleDefinition[]>([]);

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.status.set('loading');
    this.api.roles().subscribe({
      next: (r) => {
        this.roles.set(r);
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudieron cargar los roles.'));
        this.status.set('error');
      },
    });
  }
}
