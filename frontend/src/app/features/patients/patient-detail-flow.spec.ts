import { BrowserPlatformLocation, Location, PlatformLocation } from '@angular/common';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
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
const FICHA = '/pacientes/p1';

/** Aplicación completa, con su configuración real de rutas, sesión e historial. */
describe('Ficha del paciente: llegada, confirmaciones, regreso y sesión', () => {
  let http: HttpTestingController;
  let router: Router;
  let fixture: ComponentFixture<App>;
  /** Lo que devuelve el servidor al consultar la ficha. */
  let stored: typeof PATIENT;
  let detailFails: boolean;
  let hold: ((r: TestRequest) => boolean) | null;

  async function open(url: string): Promise<void> {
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
    http.expectOne('/api/auth/login').flush(fakeUser({ permissions: ['patient:read', 'patient:write', 'appointment:read'] }));
    fixture = TestBed.createComponent(App);
    router.setUpLocationChangeListener();
    await go('/pacientes');
    await go(url);
  }

  async function go(url: string): Promise<void> {
    await router.navigateByUrl(url);
    await settle();
  }

  async function settle(): Promise<void> {
    // Las pantallas se cargan al visitarlas: tras terminar la navegación quedan unas vueltas para sus consultas.
    for (let i = 0, rest = 4; i < 200 && rest > 0; i++) {
      const asking = el().querySelector('sn-unsaved-changes [role="dialog"]'); // retiene la navegación hasta que se responda
      rest = router.currentNavigation() && !asking ? 4 : rest - 1;
      await new Promise((resolve) => setTimeout(resolve, 5));
      fixture.detectChanges();
      for (const r of http.match((q) => q.method === 'GET' && !q.url.startsWith('/api/auth'))) {
        if (!r.cancelled && !hold?.(r)) {
          answer(r);
        }
      }
    }
  }

  function answer(r: TestRequest): void {
    const url = r.request.url;
    if (url === '/api/patients/p1') {
      r.flush(detailFails ? null : stored, detailFails ? { status: 500, statusText: 'x' } : {});
    } else if (url === '/api/patients') {
      r.flush({ items: [PATIENT], page: 0, size: 20, totalElements: 1, totalPages: 1 });
    } else if (url.endsWith('document-types')) {
      r.flush([{ code: 'CC', name: 'Cédula' }]);
    } else if (url.endsWith('duplicates')) {
      r.flush({ matches: [] });
    } else if (url === '/api/appointments' || url.endsWith('representatives')) {
      r.flush([]);
    } else {
      r.flush(null, { status: 404, statusText: 'x' });
    }
  }

  const el = () => fixture.nativeElement as HTMLElement;
  const page = () => el().textContent!.replace(/\s+/g, ' ');
  const confirmations = () => Array.from(el().querySelectorAll('[role="status"] .sn-notice--ok')).map((n) => n.textContent!.trim());
  const heading = () => el().querySelector('main h1')?.textContent?.trim();
  async function type(id: string, text: string, event = 'input'): Promise<void> {
    const input = el().querySelector<HTMLInputElement>(`#${id}`)!;
    input.value = text;
    input.dispatchEvent(new Event(event));
    await settle();
  }
  async function press(text: string): Promise<void> {
    Array.from(el().querySelectorAll<HTMLElement>('a, button')).filter((b) => b.textContent!.trim() === text).pop()!.click();
    await settle();
  }
  async function travel(delta: 1 | -1): Promise<void> {
    TestBed.inject(Location).historyGo(delta);
    await new Promise((resolve) => setTimeout(resolve, 30));
    await settle();
  }
  async function fillNew(): Promise<void> {
    await type('p-doctype', 'CC', 'change');
    await type('p-docnum', '000123');
    await type('p-first', 'Paciente');
    await type('p-last', 'Ficticio');
    await type('p-birth', '2000-01-31');
    await type('p-phone', '3000000000');
  }

  beforeEach(() => {
    stored = { ...PATIENT };
    detailFails = false;
    hold = null;
    vi.stubGlobal('scrollTo', () => undefined);
    localStorage.clear();
  });
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('crear: confirma una sola vez en la ficha nueva, y solo cuando el servidor responde bien', async () => {
    await open('/pacientes/nuevo');
    await fillNew();
    await press('Crear paciente');
    const post = http.expectOne((r) => r.method === 'POST');
    expect(page()).not.toContain('Paciente creado');
    post.flush(PATIENT, { status: 201, statusText: 'Created' });
    await settle();
    expect(router.url).toBe(FICHA);
    expect(heading()).toBe('Paciente Ficticio');
    expect(confirmations()).toEqual(['Paciente creado']);
  });

  it('editar: confirma y muestra los datos nuevos, sin restos de los anteriores', async () => {
    await open(FICHA);
    expect(confirmations()).toEqual([]);
    await press('Editar datos');
    await type('p-last', 'Actualizado');
    await type('p-phone', '3000000077');
    await press('Guardar cambios');
    stored = { ...PATIENT, lastName: 'Actualizado', phone: '3000000077' };
    http.expectOne((r) => r.method === 'PUT').flush(stored);
    await settle();
    expect(confirmations()).toEqual(['Cambios guardados']);
    expect(heading()).toBe('Paciente Actualizado');
    expect(page()).toContain('3000000077');
    expect(page()).not.toMatch(/Ficticio|3000000000/);
  });

  it.each([[400], [409], [500]])('si el servidor responde %s no hay confirmación, ni al volver a la ficha', async (status) => {
    await open('/pacientes/p1/editar');
    await type('p-last', 'Actualizado');
    await press('Guardar cambios');
    http.expectOne((r) => r.method === 'PUT').flush({ title: 'x' }, { status, statusText: 'x' });
    await settle();
    expect(router.url).toBe('/pacientes/p1/editar');
    expect(confirmations()).toEqual([]);
    await press('Cancelar');
    await press('Salir y descartar');
    expect(router.url).toBe(FICHA);
    expect(confirmations()).toEqual([]);
  });

  it('la confirmación no se guarda en el historial: ni Atrás y Adelante ni volver a entrar la repiten', async () => {
    await open('/pacientes/p1/editar');
    await type('p-last', 'Actualizado');
    await press('Guardar cambios');
    http.expectOne((r) => r.method === 'PUT').flush(PATIENT);
    await settle();
    expect(confirmations()).toHaveLength(1);
    // Lo que vería una recarga: la dirección y el estado de la entrada, sin rastro de la confirmación ni datos personales.
    expect(location.pathname + location.search).toBe(FICHA);
    expect(JSON.stringify(history.state)).not.toMatch(/patientSaved|updated|Ficticio|Actualizado|000123|3000000000/);
    await travel(-1);
    await travel(1);
    expect(router.url).toBe(FICHA);
    expect(confirmations()).toEqual([]);
    await press('Volver a pacientes');
    await go(FICHA);
    expect(confirmations()).toEqual([]);
  });

  it('si la ficha no carga después de guardar, confirma lo guardado y permite reintentar', async () => {
    await open('/pacientes/nuevo');
    await fillNew();
    detailFails = true;
    await press('Crear paciente');
    http.expectOne((r) => r.method === 'POST').flush(PATIENT);
    await settle();
    expect(confirmations()).toEqual(['Paciente creado']);
    expect(el().querySelector('sn-state [role="alert"]')).not.toBeNull();
    detailFails = false;
    await press('Reintentar');
    expect(heading()).toBe('Paciente Ficticio');
  });

  it('volver a la lista conserva la búsqueda, con el enlace y con Atrás; Adelante recupera la ficha', async () => {
    await open('/pacientes');
    await type('patient-q', 'ficticio');
    await new Promise((resolve) => setTimeout(resolve, 400)); // la lista espera a que se termine de escribir
    await settle();
    await press('Ficticio, Paciente');
    expect(router.url).toBe(FICHA);
    await press('Volver a pacientes');
    expect(el().querySelector<HTMLInputElement>('#patient-q')!.value).toBe('ficticio');
    await travel(-1);
    expect(router.url).toBe(FICHA);
    await travel(1);
    expect(el().querySelector<HTMLInputElement>('#patient-q')!.value).toBe('ficticio');
  });

  const locks: [string, () => void][] = [
    ['inactividad', () => {
      const now = Date.now();
      vi.spyOn(Date, 'now').mockReturnValue(now + IDLE_MS);
      window.dispatchEvent(new Event('pageshow'));
    }],
    ['cierre manual', () => TestBed.inject(SessionLock).logout()],
  ];
  it.each(locks)('%s: retira la ficha al instante y una respuesta tardía no la recupera', async (_name, lock) => {
    await open(FICHA);
    expect(page()).toContain('Paciente Ficticio');
    let late: TestRequest | undefined;
    hold = (r) => r.request.url === '/api/patients/p1' && !!(late = r);
    await go('/pacientes');
    await go(FICHA);
    expect(late).toBeDefined();
    lock();
    fixture.detectChanges();
    expect(late!.cancelled).toBe(true);
    expect(page()).not.toMatch(/Ficticio|000123|3000000000/);
    hold = null;
    await settle();
    await settle();
    expect(router.url).toMatch(/^\/login/);
    await travel(-1);
    expect(page()).not.toMatch(/Ficticio|000123|3000000000/);
  });

  it('un 401 al consultar las citas cierra la sesión y retira la ficha', async () => {
    let appointments: TestRequest | undefined;
    hold = (r) => r.request.url === '/api/appointments' && !!(appointments = r);
    await open(FICHA);
    expect(page()).toContain('Paciente Ficticio');
    appointments!.flush(null, { status: 401, statusText: 'x' });
    fixture.detectChanges();
    expect(page()).not.toMatch(/Ficticio|000123|3000000000/);
    hold = null;
    await settle();
    await settle();
    expect(router.url).toMatch(/^\/login/);
  });
});
