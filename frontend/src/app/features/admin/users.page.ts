import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormBuilder, FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { roleLabel } from '../../core/auth/auth.models';
import { SessionService } from '../../core/auth/session.service';
import { SheetComponent } from '../../shared/ui/sheet.component';
import { StateMessageComponent } from '../../shared/ui/state-message.component';
import { StatusBadgeComponent } from '../../shared/ui/status-badge.component';
import { StickyActionsComponent } from '../../shared/ui/sticky-actions.component';
import { errorMessage } from '../../shared/util/http-errors';
import { ProfessionalsApi } from '../professionals/professionals-api.service';
import { AdminApi } from './admin-api.service';
import { AdminUser, RoleDefinition } from './admin.models';

/**
 * User administration (`user:read` to see, `user:manage` to change). The backend owns every rule
 * (last administrator, self-lockout, own roles, single dentist, password policy); this page only calls it and explains
 * the answer.
 */
/** Same rule as the backend; capitals are accepted and stored in lower case. */
const USERNAME = /^\s*[A-Za-z0-9._-]{3,40}\s*$/;

@Component({
  selector: 'app-users-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, DatePipe, RouterLink, SheetComponent, StateMessageComponent, StatusBadgeComponent, StickyActionsComponent],
  template: `
    <header class="head">
      <div>
        <h1>Usuarios</h1>
        <p class="sn-hint">Cuentas de acceso del consultorio y sus roles.</p>
      </div>
      <div class="head__actions">
        @if (canProfessionals()) {
          <a class="sn-btn sn-btn--ghost" routerLink="/profesionales">Profesionales y vínculos</a>
        }
        @if (canClinic()) {
          <a class="sn-btn sn-btn--ghost" routerLink="/administracion/consultorio">Datos del consultorio</a>
        }
        @if (canAudit()) {
          <a class="sn-btn sn-btn--ghost" routerLink="/administracion/auditoria">Auditoría</a>
        }
        @if (canRoles()) {
          <a class="sn-btn sn-btn--ghost" routerLink="/administracion/roles">Roles y permisos</a>
        }
        @if (canManage()) {
          <button type="button" class="sn-btn sn-btn--gold" (click)="openCreate()">Nuevo usuario</button>
        }
      </div>
    </header>

    @if (notice(); as text) {
      <div class="sn-alert sn-alert--ok" role="status">{{ text }}</div>
    }
    @if (actionError(); as text) {
      <div class="sn-alert" role="alert">{{ text }}</div>
    }

    @switch (status()) {
      @case ('loading') {
        <sn-state kind="loading" message="Cargando usuarios…" />
      }
      @case ('error') {
        <sn-state kind="error" [message]="loadError()" (retry)="load()" />
      }
      @default {
        @if (users().length === 0) {
          <sn-state kind="empty" message="Aún no hay usuarios registrados.">
            <ng-container snAction>@if (canManage()) { <button type="button" class="sn-btn sn-btn--ghost" (click)="openCreate()">Crear usuario</button> }</ng-container>
          </sn-state>
        } @else {
          <ul class="list">
            @for (u of users(); track u.id) {
              <li class="card">
                <div class="card__main">
                  <strong>{{ u.displayName }}</strong>
                  <span class="sn-hint">Usuario: {{ u.username }}{{ u.email ? ' · ' + u.email : '' }}</span>
                  <span class="roles">{{ rolesText(u) }}</span>
                  @if (linkedProfessional(u.id); as name) {
                    <span class="sn-hint">Profesional asociado: {{ name }}</span>
                  }
                  <span class="sn-hint">
                    {{ u.lastLoginAt ? 'Último ingreso: ' + (u.lastLoginAt | date: 'dd/MM/yyyy HH:mm') : 'Nunca ha ingresado' }}
                  </span>
                </div>
                <div class="card__state">
                  <sn-status-badge [tone]="u.enabled ? 'ok' : 'muted'" [label]="u.enabled ? 'Activo' : 'Inactivo'" />
                  @if (u.locked) {
                    <sn-status-badge tone="danger" label="Bloqueado" />
                  }
                  @if (u.mustChangePassword) {
                    <sn-status-badge tone="warn" label="Cambio de contraseña pendiente" />
                  }
                </div>
                @if (canManage()) {
                  <div class="card__actions">
                    @if (u.id !== selfId()) {
                      <button type="button" class="sn-btn sn-btn--ghost" (click)="openRoles(u)">Roles</button>
                    }
                    <button type="button" class="sn-btn sn-btn--ghost" (click)="openRename(u)">Cambiar usuario</button>
                    <button type="button" class="sn-btn sn-btn--ghost" (click)="confirmReset.set(u)">Restablecer contraseña</button>
                    @if (u.id !== selfId()) {
                      <button type="button" class="sn-btn sn-btn--ghost" (click)="u.enabled ? confirmDeactivate.set(u) : activate(u)">
                        {{ u.enabled ? 'Desactivar' : 'Activar' }}
                      </button>
                    }
                  </div>
                }
              </li>
            }
          </ul>
        }
      }
    }

    @if (renameTarget(); as u) {
      <sn-sheet heading="Cambiar nombre de usuario" (closed)="renameTarget.set(null)">
        @if (formError(); as text) {
          <div class="sn-alert" role="alert">{{ text }}</div>
        }
        <p class="sn-hint">{{ u.displayName }} deberá iniciar sesión de nuevo con el nombre nuevo.</p>
        <div class="sn-field">
          <label for="usr-rename">Nombre de usuario</label>
          <input id="usr-rename" type="text" [formControl]="renameValue" maxlength="40" autocomplete="off" autocapitalize="none" spellcheck="false" />
        </div>
        <button type="button" class="sn-btn sn-btn--gold" [disabled]="busy()" (click)="saveUsername(u)">Guardar</button>
      </sn-sheet>
    }

    @if (createOpen()) {
      <sn-sheet heading="Nuevo usuario" (closed)="createOpen.set(false)">
        @if (formError(); as text) {
          <div class="sn-alert" role="alert">{{ text }}</div>
        }
        <form [formGroup]="createForm" (ngSubmit)="create()" novalidate>
          <div class="sn-field">
            <label for="usr-name">Nombre completo</label>
            <input id="usr-name" type="text" formControlName="displayName" maxlength="150" autocomplete="off" />
            @if (touched('displayName')) { <p class="sn-error">Indica el nombre.</p> }
          </div>
          <div class="sn-field">
            <label for="usr-username">Nombre de usuario</label>
            <input id="usr-username" type="text" formControlName="username" maxlength="40" autocomplete="off" autocapitalize="none" spellcheck="false" />
            <p class="sn-hint">De 3 a 40: letras sin tilde ni ñ, números, punto, guion o guion bajo.</p>
            @if (touched('username')) { <p class="sn-error">Indica un nombre de usuario válido.</p> }
          </div>
          <div class="sn-field">
            <label for="usr-email">Correo de contacto (opcional)</label>
            <input id="usr-email" type="email" formControlName="email" maxlength="100" autocomplete="off" inputmode="email" />
            @if (touched('email')) { <p class="sn-error">Indica un correo válido.</p> }
          </div>
          <fieldset class="sn-field">
            <legend>Rol</legend>
            @for (r of roles(); track r.code) {
              <label class="check">
                <input type="checkbox" [checked]="picked().has(r.code)" (change)="toggleRole(r.code)" />
                <span>{{ roleLabel(r.code) }}</span>
              </label>
            }
            @if (picked().has('DENTIST')) { <p class="sn-hint">{{ dentistPasswordNote }}</p> }
            @if (touched('roles') && picked().size === 0) { <p class="sn-error">Elige al menos un rol.</p> }
          </fieldset>
          <sn-sticky-actions>
            <button type="button" class="sn-btn sn-btn--ghost" (click)="createOpen.set(false)">Cancelar</button>
            <button type="submit" class="sn-btn sn-btn--gold" [disabled]="busy()">Crear usuario</button>
          </sn-sticky-actions>
        </form>
      </sn-sheet>
    }

    @if (rolesTarget(); as u) {
      <sn-sheet [heading]="'Roles de ' + u.displayName" (closed)="rolesTarget.set(null)">
        @if (formError(); as text) {
          <div class="sn-alert" role="alert">{{ text }}</div>
        }
        <fieldset class="sn-field">
          <legend>Roles asignados</legend>
          @for (r of roles(); track r.code) {
            <label class="check">
              <input type="checkbox" [checked]="picked().has(r.code)" (change)="toggleRole(r.code)" />
              <span>{{ roleLabel(r.code) }}</span>
            </label>
          }
        </fieldset>
        <sn-sticky-actions>
          <button type="button" class="sn-btn sn-btn--ghost" (click)="rolesTarget.set(null)">Cancelar</button>
          <button type="button" class="sn-btn sn-btn--gold" [disabled]="busy() || picked().size === 0" (click)="saveRoles(u)">Guardar roles</button>
        </sn-sticky-actions>
      </sn-sheet>
    }

    @if (confirmDeactivate(); as u) {
      <sn-sheet heading="Desactivar usuario" (closed)="confirmDeactivate.set(null)">
        <p>¿Desactivar a <strong>{{ u.displayName }}</strong>? No podrá ingresar y sus sesiones abiertas se cierran. No se elimina.</p>
        <sn-sticky-actions>
          <button type="button" class="sn-btn sn-btn--ghost" (click)="confirmDeactivate.set(null)">Cancelar</button>
          <button type="button" class="sn-btn sn-btn--danger" [disabled]="busy()" (click)="deactivate(u)">Desactivar</button>
        </sn-sticky-actions>
      </sn-sheet>
    }

    @if (confirmReset(); as u) {
      <sn-sheet heading="Restablecer contraseña" (closed)="confirmReset.set(null)">
        <p>Se generará una contraseña temporal para <strong>{{ u.displayName }}</strong>. Se muestra una sola vez y deberá cambiarla al ingresar.</p>
        @if (isDentist(u)) { <p class="sn-hint">{{ dentistPasswordNote }}</p> }
        <sn-sticky-actions>
          <button type="button" class="sn-btn sn-btn--ghost" (click)="confirmReset.set(null)">Cancelar</button>
          <button type="button" class="sn-btn sn-btn--gold" [disabled]="busy()" (click)="reset(u)">Generar contraseña</button>
        </sn-sticky-actions>
      </sn-sheet>
    }

    @if (secret(); as s) {
      <sn-sheet [heading]="s.title" (closed)="secret.set(null)">
        <p>Entrega esta contraseña temporal por un canal seguro. No se volverá a mostrar y no se envía por WhatsApp.</p>
        <p class="secret"><code>{{ s.password }}</code></p>
        <sn-sticky-actions>
          <button type="button" class="sn-btn sn-btn--gold" (click)="secret.set(null)">Ya la copié</button>
        </sn-sticky-actions>
      </sn-sheet>
    }
  `,
  styles: `
    :host { display: block; }
    .head { display: flex; flex-wrap: wrap; gap: var(--sn-space-3); justify-content: space-between; align-items: flex-start; margin-bottom: var(--sn-space-4); }
    .head h1 { margin: 0; }
    .head__actions, .card__actions, .card__state { display: flex; flex-wrap: wrap; gap: var(--sn-space-2); }
    .list { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--sn-space-3); }
    .card { display: grid; gap: var(--sn-space-3); padding: var(--sn-space-4); background: var(--sn-surface); border: 1px solid var(--sn-border); border-radius: var(--sn-radius); }
    .card__main { display: grid; gap: 0.125rem; min-width: 0; overflow-wrap: anywhere; }
    .roles { font-weight: 600; }
    .check { display: flex; align-items: center; justify-content: flex-start; gap: var(--sn-space-2); min-height: 2.75rem; }
    .check input { width: 1.375rem; height: 1.375rem; flex: none; margin: 0; }
    .secret { padding: var(--sn-space-3); background: var(--sn-surface-2); border: 1px dashed var(--sn-border); border-radius: var(--sn-radius); overflow-wrap: anywhere; }
    @media (min-width: 1024px) { .card { grid-template-columns: minmax(0, 2fr) auto auto; align-items: center; } }
  `,
})
export class UsersPage implements OnInit {
  private readonly api = inject(AdminApi);
  private readonly professionalsApi = inject(ProfessionalsApi);
  private readonly session = inject(SessionService);
  private readonly fb = inject(FormBuilder);

  protected readonly roleLabel = roleLabel;
  protected readonly dentistPasswordNote = `Quien tenga la contraseña temporal puede entrar como ${roleLabel('DENTIST')} hasta que se cambie. Entrégala solo a esa persona.`;
  protected readonly canManage = computed(() => (this.session.user(), this.session.hasPermission('user:manage')));
  protected readonly canClinic = computed(() => (this.session.user(), this.session.hasPermission('clinic:update')));
  protected readonly canRoles = computed(() => (this.session.user(), this.session.hasPermission('role:read')));
  protected readonly canAudit = computed(() => (this.session.user(), this.session.hasPermission('audit:read')));
  protected readonly canProfessionals = computed(
    () => (this.session.user(), this.session.hasPermission('clinic:update') || this.session.hasPermission('professional:link')),
  );
  /** Current links by user id (only loaded with `professional:link`). */
  private readonly linkNames = signal<Map<string, string>>(new Map());
  protected readonly selfId = computed(() => this.session.user()?.id ?? null);

  protected readonly status = signal<'loading' | 'ready' | 'error'>('loading');
  protected readonly loadError = signal('');
  protected readonly users = signal<AdminUser[]>([]);
  protected readonly roles = signal<RoleDefinition[]>([]);
  protected readonly notice = signal<string | null>(null);
  protected readonly actionError = signal<string | null>(null);
  protected readonly formError = signal<string | null>(null);
  protected readonly busy = signal(false);

  protected readonly createOpen = signal(false);
  protected readonly rolesTarget = signal<AdminUser | null>(null);
  protected readonly renameTarget = signal<AdminUser | null>(null);
  protected readonly renameValue = new FormControl('', { nonNullable: true, validators: [Validators.required, Validators.pattern(USERNAME)] });
  protected readonly confirmDeactivate = signal<AdminUser | null>(null);
  protected readonly confirmReset = signal<AdminUser | null>(null);
  protected readonly secret = signal<{ title: string; password: string } | null>(null);
  protected readonly picked = signal<Set<string>>(new Set());
  private readonly submitted = signal(false);

  protected readonly createForm = this.fb.nonNullable.group({
    displayName: ['', [Validators.required, Validators.maxLength(150)]],
    username: ['', [Validators.required, Validators.pattern(USERNAME)]],
    email: ['', [Validators.email, Validators.maxLength(100)]],
  });

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.status.set('loading');
    this.api.users().subscribe({
      next: (list) => {
        this.users.set(list);
        this.status.set('ready');
      },
      error: (e) => {
        this.loadError.set(errorMessage(e, 'No se pudieron cargar los usuarios.'));
        this.status.set('error');
      },
    });
    if (this.session.hasPermission('professional:link')) {
      this.professionalsApi.links().subscribe({
        next: (links) => this.linkNames.set(new Map(links.filter((l) => l.current).map((l) => [l.userId, l.professionalName]))),
        error: () => this.linkNames.set(new Map()),
      });
    }
    if (this.session.hasPermission('role:read')) {
      this.api.roles().subscribe({ next: (r) => this.roles.set(r), error: () => this.roles.set([]) });
    }
  }

  protected linkedProfessional(userId: string): string | null {
    return this.linkNames().get(userId) ?? null;
  }

  protected isDentist(u: AdminUser): boolean {
    return u.roles.includes('DENTIST');
  }


  protected rolesText(u: AdminUser): string {
    return u.roles.map(roleLabel).join(', ') || 'Sin roles';
  }

  protected touched(field: 'displayName' | 'username' | 'email' | 'roles'): boolean {
    if (field === 'roles') {
      return this.submitted();
    }
    const c = this.createForm.controls[field];
    return c.invalid && (c.touched || this.submitted());
  }

  protected openCreate(): void {
    this.createForm.reset({ displayName: '', username: '', email: '' });
    this.picked.set(new Set());
    this.submitted.set(false);
    this.formError.set(null);
    this.createOpen.set(true);
  }

  protected openRename(u: AdminUser): void {
    this.renameValue.reset(u.username);
    this.formError.set(null);
    this.renameTarget.set(u);
  }

  protected saveUsername(u: AdminUser): void {
    if (this.renameValue.invalid) {
      this.formError.set('Indica un nombre de usuario válido.');
      return;
    }
    this.busy.set(true);
    this.api.changeUsername(u.id, this.renameValue.value.trim()).subscribe({
      next: (updated) => {
        this.busy.set(false);
        this.renameTarget.set(null);
        this.replace(updated);
        this.notice.set('Nombre de usuario actualizado.');
      },
      error: (e) => {
        this.busy.set(false);
        this.formError.set(errorMessage(e, 'No se pudo cambiar el nombre de usuario.'));
      },
    });
  }

  protected openRoles(u: AdminUser): void {
    this.picked.set(new Set(u.roles));
    this.formError.set(null);
    this.rolesTarget.set(u);
  }

  protected toggleRole(code: string): void {
    const next = new Set(this.picked());
    if (!next.delete(code)) {
      next.add(code);
    }
    this.picked.set(next);
  }

  protected create(): void {
    this.submitted.set(true);
    if (this.createForm.invalid || this.picked().size === 0) {
      this.createForm.markAllAsTouched();
      return;
    }
    this.busy.set(true);
    const { displayName, username, email } = this.createForm.getRawValue();
    this.api.createUser({ displayName: displayName.trim(), username: username.trim(), email: email.trim(), roles: [...this.picked()] }).subscribe({
      next: (res) => {
        this.busy.set(false);
        this.createOpen.set(false);
        this.users.update((l) => [...l, res.user]);
        this.secret.set({ title: 'Usuario creado', password: res.temporaryPassword });
        this.notice.set(`Usuario ${res.user.displayName} creado.`);
      },
      error: (e) => {
        this.busy.set(false);
        this.formError.set(errorMessage(e, 'No se pudo crear el usuario.'));
      },
    });
  }

  protected saveRoles(u: AdminUser): void {
    this.busy.set(true);
    this.api.replaceRoles(u.id, [...this.picked()]).subscribe({
      next: (updated) => {
        this.busy.set(false);
        this.rolesTarget.set(null);
        this.replace(updated);
        this.notice.set('Roles actualizados.');
      },
      error: (e) => {
        this.busy.set(false);
        this.formError.set(errorMessage(e, 'No se pudieron actualizar los roles.'));
      },
    });
  }

  protected deactivate(u: AdminUser): void {
    this.toggle(u, false);
  }

  protected activate(u: AdminUser): void {
    this.toggle(u, true);
  }

  private toggle(u: AdminUser, active: boolean): void {
    this.busy.set(true);
    this.actionError.set(null);
    this.api.setActive(u.id, active).subscribe({
      next: (updated) => {
        this.busy.set(false);
        this.confirmDeactivate.set(null);
        this.replace(updated);
        this.notice.set(active ? 'Usuario activado.' : 'Usuario desactivado.');
      },
      error: (e) => {
        this.busy.set(false);
        this.confirmDeactivate.set(null);
        this.actionError.set(errorMessage(e, 'No se pudo cambiar el estado del usuario.'));
      },
    });
  }

  protected reset(u: AdminUser): void {
    this.busy.set(true);
    this.actionError.set(null);
    this.api.resetPassword(u.id).subscribe({
      next: (res) => {
        this.busy.set(false);
        this.confirmReset.set(null);
        this.secret.set({ title: 'Contraseña temporal', password: res.temporaryPassword });
        this.users.update((l) => l.map((x) => (x.id === u.id ? { ...x, mustChangePassword: true } : x)));
      },
      error: (e) => {
        this.busy.set(false);
        this.confirmReset.set(null);
        this.actionError.set(errorMessage(e, 'No se pudo restablecer la contraseña.'));
      },
    });
  }

  private replace(updated: AdminUser): void {
    this.users.update((l) => l.map((x) => (x.id === updated.id ? updated : x)));
  }
}
