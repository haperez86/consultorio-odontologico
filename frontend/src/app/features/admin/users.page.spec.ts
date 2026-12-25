import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it, vi } from 'vitest';
import { SessionService } from '../../core/auth/session.service';
import { AdminUser, RoleDefinition } from './admin.models';
import { UsersPage } from './users.page';

const USER: AdminUser = {
  id: 'u-1',
  email: 'demo@consultorio.test',
  displayName: 'Usuario Demo',
  enabled: true,
  locked: false,
  mustChangePassword: false,
  roles: ['ASSISTANT'],
  lastLoginAt: null,
  createdAt: '2026-12-16T10:00:00Z',
};
const ROLES: RoleDefinition[] = [
  { code: 'ASSISTANT', name: 'Auxiliar', description: 'd', permissions: ['patient:read'] },
  { code: 'DENTIST', name: 'Odontólogo', description: 'd', permissions: ['clinical:read'] },
];

function setup(permissions: string[], links: unknown[] = []) {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: SessionService, useValue: { user: () => ({ id: 'me' }), hasPermission: (p: string) => permissions.includes(p) } },
    ],
  });
  const fixture = TestBed.createComponent(UsersPage);
  const http = TestBed.inject(HttpTestingController);
  fixture.detectChanges();
  http.expectOne('/api/admin/users').flush([USER]);
  if (permissions.includes('professional:link')) {
    http.expectOne((r) => r.url === '/api/clinic/professional-links').flush(links);
  }
  if (permissions.includes('role:read')) {
    http.expectOne('/api/admin/roles').flush(ROLES);
  }
  fixture.detectChanges();
  return { fixture, http, el: fixture.nativeElement as HTMLElement };
}

describe('UsersPage', () => {
  it('lists users and offers management actions with user:manage', () => {
    const { el } = setup(['user:read', 'user:manage', 'role:read']);
    expect(el.textContent).toContain('Usuario Demo');
    expect(el.textContent).toContain('Nuevo usuario');
    expect(el.textContent).toContain('Restablecer contraseña');
  });

  it('offers the role editor for other accounts but not for your own', () => {
    const { fixture, el } = setup(['user:read', 'user:manage']);
    const buttons = () => [...el.querySelectorAll('.card__actions button')].map((b) => b.textContent?.trim());
    expect(buttons()).toContain('Roles');

    const page = fixture.componentInstance as unknown as { users: { set(l: AdminUser[]): void } };
    page.users.set([{ ...USER, id: 'me', roles: ['ADMIN'] }]);
    fixture.detectChanges();
    expect(buttons()).toEqual(['Restablecer contraseña']);
  });

  it('does not offer to reset the password of the dentist', () => {
    const { fixture, el } = setup(['user:read', 'user:manage']);
    const page = fixture.componentInstance as unknown as { users: { set(l: AdminUser[]): void } };
    page.users.set([{ ...USER, roles: ['DENTIST'] }]);
    fixture.detectChanges();
    expect(el.querySelector('.card__actions')?.textContent).toContain('Desactivar');
    expect(el.textContent).not.toContain('Restablecer contraseña');
  });

  it('does not offer the dentist role for new or other accounts, and explains why', () => {
    const { fixture, el } = setup(['user:read', 'user:manage', 'role:read']);
    const page = fixture.componentInstance as unknown as {
      openCreate(): void;
      openRoles(u: AdminUser): void;
      createOpen: { set(v: boolean): void };
    };
    const disabled = () => [...el.querySelectorAll<HTMLInputElement>('.check input')].map((i) => i.disabled);

    page.openCreate();
    fixture.detectChanges();
    expect(disabled()).toEqual([false, true]);
    expect(el.textContent).toContain('falta un canal seguro para entregar el acceso');

    page.createOpen.set(false);
    page.openRoles(USER);
    fixture.detectChanges();
    expect(disabled()).toEqual([false, true]);
    expect(el.textContent).toContain('falta un canal seguro para entregar el acceso');
  });

  it('warns before removing the role from the dentist', () => {
    const { fixture, el } = setup(['user:read', 'user:manage', 'role:read']);
    const page = fixture.componentInstance as unknown as { openRoles(u: AdminUser): void; toggleRole(c: string): void };
    page.openRoles({ ...USER, roles: ['DENTIST'] });
    fixture.detectChanges();
    expect(el.textContent).not.toContain('no podrás volver a asignarlo');

    page.toggleRole('DENTIST');
    fixture.detectChanges();
    expect(el.textContent).toContain('no podrás volver a asignarlo');
  });

  it('hides every management action without user:manage', () => {
    const { el } = setup(['user:read']);
    expect(el.textContent).toContain('Usuario Demo');
    expect(el.textContent).not.toContain('Nuevo usuario');
    expect(el.textContent).not.toContain('Desactivar');
  });

  it('shows the backend explanation when an action is refused', () => {
    const { fixture, http, el } = setup(['user:read', 'user:manage']);
    const page = fixture.componentInstance as unknown as { activate(u: AdminUser): void };
    page.activate({ ...USER, enabled: false });
    http.expectOne('/api/admin/users/u-1/activate').flush({ detail: 'No permitido.' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(el.querySelector('[role=alert]')?.textContent).toContain('No permitido.');
  });

  it('shows the temporary password once after resetting it', () => {
    const { fixture, http, el } = setup(['user:read', 'user:manage']);
    const page = fixture.componentInstance as unknown as { reset(u: AdminUser): void };
    page.reset(USER);
    http.expectOne('/api/admin/users/u-1/reset-password').flush({ userId: 'u-1', temporaryPassword: 'Tmp-Test-123' });
    fixture.detectChanges();
    expect(el.textContent).toContain('Tmp-Test-123');
    vi.restoreAllMocks();
  });

  it('shows the linked professional and the professionals shortcut with professional:link', () => {
    const { el } = setup(['user:read', 'professional:link'], [
      { id: 'l-1', userId: 'u-1', professionalName: 'Dra. Demo', current: true },
      { id: 'l-0', userId: 'u-1', professionalName: 'Dr. Anterior', current: false },
    ]);
    expect(el.textContent).toContain('Profesional asociado: Dra. Demo');
    expect(el.textContent).not.toContain('Dr. Anterior');
    expect(el.textContent).toContain('Profesionales y vínculos');
  });

  it('does not request links nor show the shortcut without link or clinic permissions', () => {
    const { el } = setup(['user:read']);
    expect(el.textContent).not.toContain('Profesional asociado');
    expect(el.textContent).not.toContain('Profesionales y vínculos');
  });
});
