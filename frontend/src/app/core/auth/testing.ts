import { AuthenticatedUser } from './auth.models';

/** Usuario ficticio solo para pruebas. */
export function fakeUser(overrides: Partial<AuthenticatedUser> = {}): AuthenticatedUser {
  return {
    id: 1,
    email: 'usuario.prueba@example.test',
    displayName: 'Usuario de Prueba',
    roles: ['ASSISTANT'],
    permissions: ['clinic:read'],
    mustChangePassword: false,
    ...overrides,
  };
}
