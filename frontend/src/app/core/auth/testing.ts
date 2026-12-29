import { HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { SessionService } from './session.service';
import { AuthenticatedUser } from './auth.models';

/** Usuario ficticio solo para pruebas. */
export function fakeUser(overrides: Partial<AuthenticatedUser> = {}): AuthenticatedUser {
  return {
    id: 1,
    username: 'usuario.prueba@example.test',
    displayName: 'Usuario de Prueba',
    roles: ['ASSISTANT'],
    permissions: ['clinic:read'],
    mustChangePassword: false,
    ...overrides,
  };
}

/** Inicia sesión ficticia con los permisos indicados (requiere provideHttpClient + provideHttpClientTesting). */
export function signInWith(permissions: string[]): void {
  const session = TestBed.inject(SessionService);
  const http = TestBed.inject(HttpTestingController);
  session.login({ username: 'usuario.prueba@example.test', password: 'no-real' }).subscribe();
  http.expectOne('/api/auth/login').flush(fakeUser({ permissions }));
}
