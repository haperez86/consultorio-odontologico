import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import {
  ActivatedRouteSnapshot,
  CanActivateFn,
  Router,
  RouterStateSnapshot,
  UrlTree,
  provideRouter,
} from '@angular/router';
import { Observable, firstValueFrom, isObservable, of } from 'rxjs';
import { authGuard, guestGuard, permissionGuard } from './auth.guards';
import { fakeUser } from './testing';

describe('guards', () => {
  let http: HttpTestingController;
  let router: Router;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
  });

  afterEach(() => http.verify());

  function run(guard: CanActivateFn, url = '/destino'): Promise<boolean | UrlTree> {
    const result = TestBed.runInInjectionContext(() =>
      guard({} as ActivatedRouteSnapshot, { url } as RouterStateSnapshot),
    );
    const obs = (isObservable(result) ? result : of(result)) as Observable<boolean | UrlTree>;
    return firstValueFrom(obs);
  }

  const answerMe = (body: object | null, status = 200) =>
    http.expectOne('/api/auth/me').flush(body, { status, statusText: 'x' });

  it('authGuard sin sesión redirige a /login con returnUrl', async () => {
    const p = run(authGuard, '/clinica');
    answerMe(null, 401);
    const result = await p;
    expect(router.serializeUrl(result as UrlTree)).toBe('/login?returnUrl=%2Fclinica');
  });

  it('authGuard con sesión permite el paso', async () => {
    const p = run(authGuard);
    answerMe(fakeUser());
    expect(await p).toBe(true);
  });

  it('authGuard con mustChangePassword redirige a /cambiar-contrasena', async () => {
    const p = run(authGuard);
    answerMe(fakeUser({ mustChangePassword: true }));
    expect(router.serializeUrl((await p) as UrlTree)).toBe('/cambiar-contrasena');
  });

  it('authGuard no vuelve a consultar /me una vez inicializado', async () => {
    const first = run(authGuard);
    answerMe(fakeUser());
    await first;
    expect(await run(authGuard)).toBe(true);
  });

  it('permissionGuard permite con el permiso requerido', async () => {
    const p = run(permissionGuard('clinic:read'));
    answerMe(fakeUser({ permissions: ['clinic:read'] }));
    expect(await p).toBe(true);
  });

  it('permissionGuard sin permiso redirige a /sin-acceso', async () => {
    const p = run(permissionGuard('user:manage'));
    answerMe(fakeUser({ permissions: ['clinic:read'] }));
    expect(router.serializeUrl((await p) as UrlTree)).toBe('/sin-acceso');
  });

  it('permissionGuard sin sesión redirige a /login', async () => {
    const p = run(permissionGuard('clinic:read'));
    answerMe(null, 401);
    expect(router.serializeUrl((await p) as UrlTree)).toBe('/login');
  });

  it('guestGuard con sesión redirige al panel', async () => {
    const p = run(guestGuard);
    answerMe(fakeUser());
    expect(router.serializeUrl((await p) as UrlTree)).toBe('/');
  });

  it('guestGuard sin sesión permite ver el login', async () => {
    const p = run(guestGuard);
    answerMe(null, 401);
    expect(await p).toBe(true);
  });
});
