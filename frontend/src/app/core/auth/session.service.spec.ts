import { provideHttpClient, withXsrfConfiguration } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { SessionService } from './session.service';
import { fakeUser } from './testing';

describe('SessionService', () => {
  let service: SessionService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withXsrfConfiguration({ cookieName: 'XSRF-TOKEN', headerName: 'X-XSRF-TOKEN' })),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(SessionService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('login guarda el usuario en memoria', () => {
    service.login({ username: 'a@example.test', password: 'x' }).subscribe();
    const req = http.expectOne('/api/auth/login');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ username: 'a@example.test', password: 'x' });
    req.flush(fakeUser());
    expect(service.isAuthenticated()).toBe(true);
    expect(service.user()?.displayName).toBe('Usuario de Prueba');
  });

  it('login fallido no deja sesión', () => {
    let status = 0;
    service.login({ username: 'a@example.test', password: 'mala' }).subscribe({
      error: (e) => (status = e.status),
    });
    http.expectOne('/api/auth/login').flush({ detail: 'x' }, { status: 401, statusText: 'Unauthorized' });
    expect(status).toBe(401);
    expect(service.isAuthenticated()).toBe(false);
  });

  it('me con 401 marca "sin sesión" e inicializado', () => {
    let result: unknown = 'pendiente';
    service.me().subscribe((u) => (result = u));
    http.expectOne('/api/auth/me').flush(null, { status: 401, statusText: 'Unauthorized' });
    expect(result).toBeNull();
    expect(service.initialized()).toBe(true);
    expect(service.isAuthenticated()).toBe(false);
  });

  it('me con 200 carga el usuario', () => {
    service.me().subscribe();
    http.expectOne('/api/auth/me').flush(fakeUser({ roles: ['ADMIN'] }));
    expect(service.user()?.roles).toEqual(['ADMIN']);
    expect(service.initialized()).toBe(true);
  });

  it('logout limpia la sesión aunque el servidor falle', () => {
    service.login({ username: 'a@example.test', password: 'x' }).subscribe();
    http.expectOne('/api/auth/login').flush(fakeUser());
    service.logout().subscribe();
    http.expectOne('/api/auth/logout').flush(null, { status: 500, statusText: 'Error' });
    expect(service.isAuthenticated()).toBe(false);
  });

  it('changePassword quita mustChangePassword', () => {
    service.login({ username: 'a@example.test', password: 'x' }).subscribe();
    http.expectOne('/api/auth/login').flush(fakeUser({ mustChangePassword: true }));
    expect(service.mustChangePassword()).toBe(true);
    service.changePassword({ currentPassword: 'a', newPassword: 'b' }).subscribe();
    const req = http.expectOne('/api/auth/change-password');
    expect(req.request.body).toEqual({ currentPassword: 'a', newPassword: 'b' });
    req.flush(null, { status: 204, statusText: 'No Content' });
    expect(service.mustChangePassword()).toBe(false);
  });

  it('hasPermission consulta permissions[]', () => {
    service.login({ username: 'a@example.test', password: 'x' }).subscribe();
    http.expectOne('/api/auth/login').flush(fakeUser({ permissions: ['clinic:read'] }));
    expect(service.hasPermission('clinic:read')).toBe(true);
    expect(service.hasPermission('user:manage')).toBe(false);
  });

  it('no usa localStorage ni sessionStorage', () => {
    service.login({ username: 'a@example.test', password: 'x' }).subscribe();
    http.expectOne('/api/auth/login').flush(fakeUser());
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
  });
});
