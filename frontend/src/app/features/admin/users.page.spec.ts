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
  username: 'demo',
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
    expect(buttons()).toEqual(['Cambiar usuario', 'Restablecer contraseña']);
  });

  it('renames an account and shows the new username', () => {
    const { fixture, el } = setup(['user:read', 'user:manage']);
    [...el.querySelectorAll<HTMLButtonElement>('.card__actions button')].find((b) => b.textContent?.trim() === 'Cambiar usuario')!.click();
    fixture.detectChanges();
    const input = el.querySelector<HTMLInputElement>('#usr-rename')!;
    input.value = 'nuevo.nombre';
    input.dispatchEvent(new Event('input'));
    [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === 'Guardar')!.click();

    const req = TestBed.inject(HttpTestingController).expectOne(`/api/admin/users/${USER.id}/username`);
    expect(req.request.body).toEqual({ username: 'nuevo.nombre' });
    req.flush({ ...USER, username: 'nuevo.nombre' });
    fixture.detectChanges();
    expect(el.querySelector('.card')!.textContent).toContain('Usuario: nuevo.nombre');
  });

  it('offers to reset the dentist password and says what that password allows', () => {
    const { fixture, el } = setup(['user:read', 'user:manage', 'role:read']);
    const page = fixture.componentInstance as unknown as { users: { set(l: AdminUser[]): void } };
    page.users.set([{ ...USER, roles: ['DENTIST'] }]);
    fixture.detectChanges();
    const reset = [...el.querySelectorAll<HTMLButtonElement>('.card__actions button')].find((b) => b.textContent?.includes('Restablecer'));
    reset!.click();
    fixture.detectChanges();
    expect(el.textContent).toContain('puede entrar como Odontólogo principal hasta que se cambie');
  });

  it('offers the dentist role for new and other accounts, with the same warning once picked', () => {
    const { fixture, el } = setup(['user:read', 'user:manage', 'role:read']);
    const page = fixture.componentInstance as unknown as { openCreate(): void; toggleRole(c: string): void };
    page.openCreate();
    fixture.detectChanges();
    expect([...el.querySelectorAll<HTMLInputElement>('.check input')].map((i) => i.disabled)).toEqual([false, false]);
    expect(el.textContent).not.toContain('puede entrar como');

    page.toggleRole('DENTIST');
    fixture.detectChanges();
    expect(el.textContent).toContain('puede entrar como Odontólogo principal hasta que se cambie');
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
