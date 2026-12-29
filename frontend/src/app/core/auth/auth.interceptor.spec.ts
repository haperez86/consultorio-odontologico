import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { authInterceptor } from './auth.interceptor';
import { SessionService } from './session.service';
import { fakeUser } from './testing';

describe('authInterceptor', () => {
  let http: HttpClient;
  let controller: HttpTestingController;
  let session: SessionService;
  let navigate: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    navigate = vi.fn().mockResolvedValue(true);
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: Router, useValue: { navigate } },
      ],
    });
    http = TestBed.inject(HttpClient);
    controller = TestBed.inject(HttpTestingController);
    session = TestBed.inject(SessionService);
  });

  afterEach(() => controller.verify());

  function loginFirst(): void {
    session.login({ username: 'a@example.test', password: 'x' }).subscribe();
    controller.expectOne('/api/auth/login').flush(fakeUser());
  }

  it('envía credenciales en llamadas a /api', () => {
    http.get('/api/clinic').subscribe();
    const req = controller.expectOne('/api/clinic');
    expect(req.request.withCredentials).toBe(true);
    req.flush({});
  });

  it('ante 401 limpia la sesión y redirige a /login', () => {
    loginFirst();
    http.get('/api/clinic').subscribe({ error: () => undefined });
    controller.expectOne('/api/clinic').flush(null, { status: 401, statusText: 'Unauthorized' });
    expect(session.isAuthenticated()).toBe(false);
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });

  it('no redirige en 401 de login (credenciales incorrectas)', () => {
    http.post('/api/auth/login', {}).subscribe({ error: () => undefined });
    controller.expectOne('/api/auth/login').flush(null, { status: 401, statusText: 'Unauthorized' });
    expect(navigate).not.toHaveBeenCalled();
  });

  it('no limpia la sesión ante 403', () => {
    loginFirst();
    http.get('/api/clinic').subscribe({ error: () => undefined });
    controller.expectOne('/api/clinic').flush(null, { status: 403, statusText: 'Forbidden' });
    expect(session.isAuthenticated()).toBe(true);
    expect(navigate).not.toHaveBeenCalled();
  });
});
