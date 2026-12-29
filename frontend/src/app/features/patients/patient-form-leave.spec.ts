import { BrowserPlatformLocation, Location, PlatformLocation } from '@angular/common';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { App } from '../../app';
import { appConfig } from '../../app.config';
import { authInterceptor } from '../../core/auth/auth.interceptor';
import { SessionLock } from '../../core/auth/session-lock.service';
import { SessionService } from '../../core/auth/session.service';
import { fakeUser } from '../../core/auth/testing';
import { IDLE_MS } from '../../core/auth/user-activity.service';

const PATIENT = {
  id: 'p1', documentType: 'CC', documentNumber: '000123', firstName: 'Paciente', lastName: 'Ficticio', birthDate: '2000-01-31', age: 26,
  minor: false, needsRepresentative: false, sex: null, phone: '3000000000', secondaryPhone: null, email: null, address: null, city: null, status: 'ACTIVE',
};
const ALL = ['patient:read', 'patient:write', 'appointment:read'];

/** Aplicación completa, con su configuración real de rutas, menú e historial. */
describe('Salir de un formulario de paciente con cambios sin guardar', () => {
  let http: HttpTestingController;
  let router: Router;
  let fixture: ComponentFixture<App>;

  async function open(url: string, permissions = ALL): Promise<void> {
    history.replaceState(null, '', '/');
    TestBed.configureTestingModule({
      providers: [
        ...appConfig.providers,
        { provide: PlatformLocation, useClass: BrowserPlatformLocation },
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
    TestBed.inject(SessionService).login({ username: 'usuario.prueba@example.test', password: 'no-real' }).subscribe();
    http.expectOne('/api/auth/login').flush(fakeUser({ permissions }));
    fixture = TestBed.createComponent(App);
    router.setUpLocationChangeListener();
    await router.navigateByUrl('/pacientes');
    await settle();
    await router.navigateByUrl(url);
    await settle();
  }

  async function settle(): Promise<void> {
    // Las pantallas se cargan al visitarlas: se espera a que termine la navegación, salvo que la retenga el aviso.
    for (let i = 0; i < 4 || (i < 200 && router.currentNavigation() && dialogs() === 0); i++) {
      await new Promise((resolve) => setTimeout(resolve, 5));
      fixture.detectChanges();
      for (const r of http.match((q) => q.method === 'GET' && !q.url.startsWith('/api/auth'))) {
        if (r.cancelled) {
          continue;
        }
        const list = r.request.url === '/api/patients';
        const types = r.request.url.endsWith('document-types');
        const one = r.request.url === '/api/patients/p1';
        r.flush(types ? [{ code: 'CC', name: 'Cédula' }] : one ? PATIENT : list ? { items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 } : null, one || list || types ? {} : { status: 404, statusText: 'x' });
      }
    }
  }

  const el = () => fixture.nativeElement as HTMLElement;
  const dialogs = () => el().querySelectorAll('sn-unsaved-changes [role="dialog"]').length;
  const value = () => el().querySelector<HTMLInputElement>('#p-first')?.value;
  async function type(text = 'Cambiado'): Promise<void> {
    const input = el().querySelector<HTMLInputElement>('#p-first')!;
    input.value = text;
    input.dispatchEvent(new Event('input'));
    await settle();
  }
  async function press(text: string): Promise<void> {
    Array.from(el().querySelectorAll<HTMLElement>('a, button')).filter((b) => b.textContent!.trim() === text).pop()!.click();
    await settle();
  }
  async function back(): Promise<void> {
    TestBed.inject(Location).back();
    await new Promise((resolve) => setTimeout(resolve, 30));
    await settle();
  }
  const unload = () => {
    const e = new Event('beforeunload', { cancelable: true });
    window.dispatchEvent(e);
    return e.defaultPrevented;
  };

  beforeEach(() => {
    vi.stubGlobal('scrollTo', () => undefined);
    localStorage.clear();
  });
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it.each([['/pacientes/nuevo', '/pacientes'], ['/pacientes/p1/editar', '/pacientes/p1']])('%s: Cancelar sin cambios, o tras deshacerlos, sale sin preguntar', async (url, target) => {
    await open(url);
    const original = value()!;
    await type();
    await type(original);
    expect(unload()).toBe(false);
    await press('Cancelar');
    expect(dialogs()).toBe(0);
    expect(router.url).toBe(target);
  });

  it.each([['/pacientes/nuevo', '/pacientes'], ['/pacientes/p1/editar', '/pacientes/p1']])('%s: Cancelar con cambios pregunta; se puede seguir o descartar', async (url, target) => {
    await open(url);
    await type();
    expect(unload()).toBe(true);
    await press('Cancelar');
    expect(dialogs()).toBe(1);
    expect(router.url).toBe(url);
    await press('Continuar editando');
    expect(dialogs()).toBe(0);
    expect(value()).toBe('Cambiado');
    await press('Cancelar');
    await press('Salir y descartar');
    expect(router.url).toBe(target);
    expect(dialogs()).toBe(0);
    expect(unload()).toBe(false);
  });

  it('Atrás pregunta, y tras seguir editando el historial queda intacto', async () => {
    await open('/pacientes/nuevo');
    await type();
    await back();
    expect(dialogs()).toBe(1);
    await press('Continuar editando');
    await new Promise((resolve) => setTimeout(resolve, 30));
    expect(location.pathname).toBe('/pacientes/nuevo');
    expect(value()).toBe('Cambiado');
    await back();
    expect(dialogs()).toBe(1);
    await press('Salir y descartar');
    expect(location.pathname).toBe('/pacientes'); // la lista sigue siendo la entrada anterior
    expect(router.url).toBe('/pacientes');
  });

  it('el menú pregunta una sola vez aunque se insista, y Escape permite seguir', async () => {
    await open('/pacientes/p1/editar');
    await type();
    await press('Agenda');
    await press('Pacientes');
    expect(dialogs()).toBe(1);
    expect(el().querySelector('[role="dialog"]')!.textContent).toContain('Paciente Ficticio');
    el().querySelector('[role="dialog"]')!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    await settle();
    expect(dialogs()).toBe(0);
    expect(router.url).toBe('/pacientes/p1/editar');
    await press('Agenda');
    await press('Salir y descartar');
    expect(router.url).toMatch(/^\/agenda/);
  });

  it('«Cerrar sesión» pregunta; el guardado correcto no', async () => {
    await open('/pacientes/p1/editar');
    await type();
    el().querySelector<HTMLButtonElement>('.usermenu__toggle')!.click();
    await settle();
    await press('Cerrar sesión');
    expect(dialogs()).toBe(1);
    expect(TestBed.inject(SessionService).isAuthenticated()).toBe(true);
    await press('Continuar editando');
    await press('Guardar cambios');
    http.expectOne((r) => r.method === 'PUT').flush(PATIENT);
    await settle();
    expect(dialogs()).toBe(0);
    expect(router.url).toBe('/pacientes/p1');
    expect(unload()).toBe(false);
  });

  it('si se sale mientras guarda, la respuesta no trae de vuelta al usuario', async () => {
    await open('/pacientes/p1/editar');
    await type();
    await press('Guardar cambios');
    const put = http.expectOne((r) => r.method === 'PUT');
    await press('Pacientes');
    await press('Salir y descartar');
    put.flush(PATIENT);
    await settle();
    expect(router.url).toBe('/pacientes');
  });

  const locks: [string, () => void][] = [
    ['inactividad', () => {
      const now = Date.now();
      vi.spyOn(Date, 'now').mockReturnValue(now + IDLE_MS);
      window.dispatchEvent(new Event('pageshow'));
    }],
    ['401', () => TestBed.inject(SessionLock).expire()],
  ];
  for (const [name, lock] of locks) {
    it.each([['sin aviso abierto', false], ['con el aviso abierto por Atrás', true]])(`${name}, %s: el bloqueo no espera al formulario`, async (_n, asking) => {
      await open('/pacientes/p1/editar');
      await type();
      if (asking) {
        await back();
        expect(dialogs()).toBe(1);
      }
      lock();
      fixture.detectChanges();
      expect(el().querySelector('app-patient-form-page, [role="dialog"]')).toBeNull();
      expect(unload()).toBe(false);
      await settle();
      await settle();
      expect(router.url).toMatch(/^\/login/);
      expect(el().textContent).not.toContain('Cambiado');
    });
  }

  it.each([['ADMIN o ASSISTANT', ALL, true], ['sin permiso de escritura', ['patient:read'], false]])('%s: el acceso al formulario no cambia', async (_n, permissions, allowed) => {
    await open('/pacientes/nuevo', permissions);
    expect(router.url).toBe(allowed ? '/pacientes/nuevo' : '/sin-acceso');
  });
});
