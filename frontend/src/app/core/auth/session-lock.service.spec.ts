import { Location } from '@angular/common';
import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { App } from '../../app';
import { routes } from '../../app.routes';
import { AppointmentOrigin } from '../../features/agenda/appointment-origin.service';
import { AuthenticatedUser } from './auth.models';
import { authInterceptor } from './auth.interceptor';
import { LAST_ACTIVITY_KEY, LOCK_KEY } from './browser-store';
import { SessionLock } from './session-lock.service';
import { SessionService } from './session.service';
import { fakeUser } from './testing';
import { IS_USER_EVENT } from './user-activity.service';

const MINUTE = 60_000;
const NAME = 'Paciente Ficticio';
const ALL = [
  'dashboard:read', 'appointment:read', 'appointment:write', 'patient:read', 'patient:write', 'clinical:read', 'document:read', 'template:manage',
  'finance:read', 'finance:report', 'service:read', 'service:manage', 'clinic:update', 'professional:link', 'user:read', 'role:read', 'messaging:read',
];
/** Una pantalla de cada módulo. */
const MODULES: Record<string, string> = {
  Panel: '/', Agenda: '/agenda', Cita: '/citas/a1', Pacientes: '/pacientes', Ficha: '/pacientes/p1', 'Historia clínica': '/pacientes/p1/historia',
  Documentos: '/documentos', 'Documentos del paciente': '/pacientes/p1/documentos', Finanzas: '/finanzas', Cuenta: '/pacientes/p1/cuenta',
  Servicios: '/servicios', Profesionales: '/profesionales', Administración: '/administracion', WhatsApp: '/whatsapp',
};

describe('SessionLock: cierre global de la sesión', () => {
  const wait = globalThis.setTimeout.bind(globalThis);
  let http: HttpTestingController;
  let fixture: ComponentFixture<App>;
  let router: Router;
  let me: { status: number; body: AuthenticatedUser | null };

  beforeEach(() => {
    localStorage.clear();
    vi.useFakeTimers({ toFake: ['Date', 'setTimeout', 'clearTimeout', 'setInterval', 'clearInterval'] });
    vi.setSystemTime(new Date('2026-12-11T12:00:00Z'));
    me = { status: 200, body: fakeUser({ permissions: ALL }) };
  });
  afterEach(() => {
    fixture?.destroy();
    vi.useRealTimers();
  });

  /** Deja avanzar la carga perezosa y el enrutador; el reloj simulado apenas se mueve. */
  async function settle(): Promise<void> {
    for (let i = 0; i < 600; i++) {
      vi.advanceTimersByTime(1);
      await new Promise((r) => wait(r, i < 8 ? 0 : 5));
      http.match('/api/auth/me').forEach((r) => r.flush(me.body, { status: me.status, statusText: 'x' }));
      http.match('/api/public/branding').forEach((r) => !r.cancelled && r.flush({ clinicName: 'Consultorio', productName: 'X' }));
      fixture.detectChanges();
      if (i > 8 && !router.currentNavigation()) {
        break;
      }
    }
  }
  /** Abre la aplicación como en una carga completa de la página. */
  async function open(url: string): Promise<void> {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideRouter(routes, withComponentInputBinding()),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: IS_USER_EVENT, useValue: () => true },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
    fixture = TestBed.createComponent(App);
    router.setUpLocationChangeListener();
    void router.navigateByUrl(url);
    await settle();
  }
  const el = () => fixture.nativeElement as HTMLElement;
  const path = () => router.url.split('?')[0];
  const act = () => document.body.dispatchEvent(new Event('click', { bubbles: true }));
  const data = () => http.match((r) => !/^\/api\/(auth|public)\//.test(r.url));
  const logout = () => http.match('/api/auth/logout').filter((r) => !r.cancelled);
  const closed = () => {
    expect(el().querySelector('app-shell')).toBeNull();
    expect(el().textContent).not.toContain(NAME);
    expect(TestBed.inject(SessionService).isAuthenticated()).toBe(false);
  };
  const patients = (reqs: TestRequest[]) =>
    reqs.filter((r) => r.request.url === '/api/patients').forEach((r) =>
      r.flush({ items: [{ id: 'p1', firstName: 'Paciente', lastName: 'Ficticio', documentType: 'CC', documentNumber: '1', active: true, status: 'ACTIVE' }], total: 1, page: 0, size: 20 }),
    );
  async function openPatients(): Promise<void> {
    await open('/pacientes');
    patients(data());
    await settle();
    expect(el().textContent).toContain('Ficticio');
  }
  async function login(status = 200, user = me.body!): Promise<void> {
    const set = (id: string, value: string) => {
      const input = el().querySelector<HTMLInputElement>(id)!;
      input.value = value;
      input.dispatchEvent(new Event('input'));
    };
    set('#username', 'usuario.prueba@example.test');
    set('#password', 'no-real');
    el().querySelector('form')!.dispatchEvent(new Event('submit'));
    http.expectOne('/api/auth/login').flush(status === 200 ? user : null, { status, statusText: 'x' });
    await settle();
  }

  it('sigue disponible mientras hay interacción', async () => {
    await openPatients();
    for (let i = 0; i < 6; i++) {
      vi.advanceTimersByTime(4 * MINUTE);
      act();
    }
    fixture.detectChanges();
    expect(el().textContent).toContain('Ficticio');
    expect(logout()).toHaveLength(0);
  });

  for (const [name, url] of Object.entries(MODULES)) {
    it(`${name}: a los 5 minutos retira toda la interfaz, cancela lo pendiente y exige iniciar sesión`, async () => {
      await open(url);
      expect(path()).not.toBe('/login');
      expect(el().querySelector('app-shell')).not.toBeNull();
      const pending = data().filter((r) => !r.cancelled);
      vi.advanceTimersByTime(5 * MINUTE);
      fixture.detectChanges();
      closed(); // antes de que termine de cargar el inicio de sesión
      expect(pending.every((r) => r.cancelled)).toBe(true);
      expect(logout()).toHaveLength(1);
      await settle();
      expect(path()).toBe('/login');
      expect(el().querySelector('h1')!.textContent).toContain('Sesión bloqueada');
      expect(data()).toHaveLength(0);
    });
  }

  it('ni los clics, ni volver a la pestaña, ni Atrás, ni otra ruta devuelven los datos', async () => {
    await open('/agenda');
    await router.navigateByUrl('/pacientes');
    await settle();
    patients(data());
    await settle();
    vi.advanceTimersByTime(5 * MINUTE);
    await settle();
    data();
    act();
    document.dispatchEvent(new Event('visibilitychange'));
    window.dispatchEvent(new Event('focus'));
    await settle();
    closed();
    const location = TestBed.inject(Location);
    for (const move of [() => location.back(), () => location.forward(), () => void router.navigateByUrl('/pacientes/p1/historia')]) {
      move();
      await settle();
      closed();
      expect(path()).toBe('/login');
    }
    expect(data()).toHaveLength(0);
  });

  it('solo una autenticación correcta recupera el acceso, y los datos se vuelven a consultar', async () => {
    await openPatients();
    vi.advanceTimersByTime(5 * MINUTE);
    logout().forEach((r) => r.flush(null));
    await settle();
    await login(401);
    closed();
    expect(path()).toBe('/login');
    expect(el().textContent).toContain('Usuario o contraseña incorrectos.');
    expect(localStorage.getItem(LOCK_KEY)).toBe('inactividad');
    await login();
    expect(path()).toBe('/pacientes');
    expect(el().textContent).not.toContain('Ficticio');
    patients(data());
    await settle();
    expect(el().textContent).toContain('Ficticio');
    expect(localStorage.getItem(LOCK_KEY)).toBeNull();
    vi.advanceTimersByTime(5 * MINUTE);
    await settle();
    closed(); // el control vuelve a empezar tras entrar
  });

  it('si entra otra persona no hereda la pantalla de la anterior', async () => {
    await open('/pacientes/p1');
    vi.advanceTimersByTime(5 * MINUTE);
    logout().forEach((r) => r.flush(null));
    await settle();
    await login(200, fakeUser({ id: 2, permissions: ALL }));
    expect(path()).toBe('/');
  });

  it('el inicio de sesión espera a que termine el cierre anterior', async () => {
    await open('/pacientes');
    vi.advanceTimersByTime(5 * MINUTE);
    await settle();
    const [closing] = logout();
    const session = TestBed.inject(SessionService);
    session.login({ username: 'a@example.test', password: 'x' }).subscribe();
    http.expectNone('/api/auth/login');
    closing.flush(null);
    http.expectOne('/api/auth/login').flush(me.body);
    expect(session.isAuthenticated()).toBe(true);
  });

  it('un 401 cierra al instante aunque haya actividad; varios a la vez, una sola vez', async () => {
    await openPatients();
    act();
    const client = TestBed.inject(HttpClient);
    const late = vi.fn();
    ['/api/patients/p1', '/api/appointments', '/api/finance/x'].forEach((u) => client.get(u).subscribe({ next: late, error: () => undefined }));
    const navigate = vi.spyOn(router, 'navigate');
    const [first, ...rest] = data();
    first.flush(null, { status: 401, statusText: 'Unauthorized' });
    fixture.detectChanges();
    closed();
    expect(rest.every((r) => r.cancelled)).toBe(true);
    TestBed.inject(SessionLock).expire();
    TestBed.inject(SessionLock).expire();
    await settle();
    expect(navigate).toHaveBeenCalledExactlyOnceWith(['/login']);
    expect(late).not.toHaveBeenCalled();
    expect(el().textContent).toContain('Tu sesión terminó.');
    expect(logout()).toHaveLength(0);
    expect(data()).toHaveLength(0);
  });

  it('un 403 no cierra la sesión', async () => {
    await openPatients();
    TestBed.inject(HttpClient).get('/api/finance/x').subscribe({ error: () => undefined });
    http.expectOne('/api/finance/x').flush(null, { status: 403, statusText: 'Forbidden' });
    await settle();
    expect(el().textContent).toContain('Ficticio');
  });

  it('limpia lo guardado en memoria y en el navegador no queda ningún dato', async () => {
    await open('/pacientes/p1');
    const origin = TestBed.inject(AppointmentOrigin);
    expect(origin.current().url).toBe('/pacientes/p1');
    vi.advanceTimersByTime(5 * MINUTE);
    expect(origin.current().url).toBe('/agenda');
    await settle();
    expect(Object.keys(localStorage)).toEqual([LOCK_KEY]);
    expect(localStorage.getItem(LOCK_KEY)).toBe('inactividad');
    expect(sessionStorage).toHaveLength(0);
  });

  it('recargar tras el bloqueo no consulta ni recupera la sesión, aunque el cierre no llegara al servidor', async () => {
    await openPatients();
    vi.advanceTimersByTime(5 * MINUTE);
    logout().forEach((r) => r.error(new ProgressEvent('error')));
    await settle();
    fixture.destroy();
    const asked = vi.spyOn(SessionService.prototype, 'me');
    await open('/pacientes');
    expect(asked).not.toHaveBeenCalled();
    expect(path()).toBe('/login');
    closed();
    asked.mockRestore();
  });

  it('reabrir el navegador después del plazo exige iniciar sesión; antes, no', async () => {
    localStorage.setItem(LAST_ACTIVITY_KEY, String(Date.now() - 4 * MINUTE));
    await open('/pacientes');
    expect(path()).toBe('/pacientes');
    fixture.destroy();
    localStorage.setItem(LAST_ACTIVITY_KEY, String(Date.now() - 5 * MINUTE));
    await open('/pacientes');
    expect(path()).toBe('/login');
    expect(logout()).toHaveLength(1);
  });

  it('el cierre en otra pestaña cierra esta', async () => {
    await openPatients();
    localStorage.setItem(LOCK_KEY, 'manual');
    window.dispatchEvent(new StorageEvent('storage', { key: LOCK_KEY, newValue: 'manual' }));
    fixture.detectChanges();
    closed();
    expect(logout()).toHaveLength(0);
  });

  it('una página congelada que no se enteró del cierre en otra pestaña se cierra al volver', async () => {
    await openPatients();
    localStorage.setItem(LOCK_KEY, 'manual');
    window.dispatchEvent(new Event('pageshow'));
    fixture.detectChanges();
    closed();
  });

  it('entrar tras una visita reciente cuya sesión ya no existía no hereda aquel plazo', async () => {
    localStorage.setItem(LAST_ACTIVITY_KEY, String(Date.now() - 4 * MINUTE));
    me = { status: 401, body: null };
    await open('/pacientes');
    expect(path()).toBe('/login');
    vi.advanceTimersByTime(3 * MINUTE);
    await login(200, fakeUser({ permissions: ALL }));
    expect(path()).toBe('/');
    vi.advanceTimersByTime(4 * MINUTE);
    await settle();
    expect(path()).toBe('/');
  });

  it('un 401 de la firma pública no cierra la sesión del consultorio', async () => {
    await openPatients();
    TestBed.inject(HttpClient).get('/api/public/x').subscribe({ error: () => undefined });
    http.expectOne('/api/public/x').flush(null, { status: 401, statusText: 'x' });
    expect(TestBed.inject(SessionService).isAuthenticated()).toBe(true);
  });

  it('«Cerrar sesión» retira los datos sin esperar al servidor y no habla de bloqueo', async () => {
    await openPatients();
    [...el().querySelectorAll('button')].find((b) => b.classList.contains('usermenu__toggle'))!.click();
    fixture.detectChanges();
    [...el().querySelectorAll('button')].find((b) => b.textContent!.includes('Cerrar sesión'))!.click();
    fixture.detectChanges();
    closed();
    expect(logout()).toHaveLength(1);
    await settle();
    expect(el().querySelector('h1')!.textContent).toContain('Iniciar sesión');
    expect(el().querySelector('sn-notice')).toBeNull();
  });

  it('ADMIN, DENTIST y ASSISTANT recuperan exactamente los permisos que envía el servidor', async () => {
    const roles = { ADMIN: ['user:read', 'finance:read'], DENTIST: ['clinical:read', 'patient:read'], ASSISTANT: ['appointment:read', 'patient:read'] };
    for (const [role, permissions] of Object.entries(roles)) {
      localStorage.clear();
      me = { status: 200, body: fakeUser({ roles: [role], permissions }) };
      await open('/');
      const links = () => [...el().querySelectorAll('.sidebar .navlink')].map((a) => a.textContent!.trim());
      const before = links();
      vi.advanceTimersByTime(5 * MINUTE);
      logout().forEach((r) => r.flush(null));
      await settle();
      await login();
      expect(TestBed.inject(SessionService).user()).toEqual(me.body);
      expect(links()).toEqual(before);
      if (role !== 'ADMIN') {
        void router.navigateByUrl('/administracion');
        await settle();
        expect(path()).toBe('/sin-acceso');
      }
      fixture.destroy();
    }
  });
});
