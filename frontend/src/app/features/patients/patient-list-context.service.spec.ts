import { BrowserPlatformLocation, Location, PlatformLocation } from '@angular/common';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { NavigationEnd, NavigationSkipped, Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { filter, take } from 'rxjs';
import { authInterceptor } from '../../core/auth/auth.interceptor';
import { LOCK_KEY } from '../../core/auth/browser-store';
import { SessionLock } from '../../core/auth/session-lock.service';
import { SessionService } from '../../core/auth/session.service';
import { fakeUser } from '../../core/auth/testing';
import { IDLE_MS } from '../../core/auth/user-activity.service';
import { PatientDetailPage } from './patient-detail.page';
import { PatientListContext } from './patient-list-context.service';
import { PatientListPage } from './patient-list.page';

@Component({ template: 'otra pantalla' })
class OtherPage {}

const ITEM = {
  id: 'p1', firstName: 'Ficticio', lastName: 'Ejemplo', documentType: 'CC', documentNumber: '0000001', phone: null,
  birthDate: '2000-01-31', age: 26, minor: false, needsRepresentative: false, status: 'ACTIVE',
};
const SECRET = 'ejemplo';

describe('PatientListContext: volver a la lista sin perder el contexto', () => {
  let http: HttpTestingController;
  let harness: RouterTestingHarness;
  let urls: string[];
  let states: string[];
  let stored: string[];

  /** Arranca la aplicación desde cero, como al recargar o abrir una pestaña: la memoria anterior desaparece. */
  async function boot(url: string, userId = 1): Promise<void> {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideRouter(
          [
            { path: 'pacientes', component: PatientListPage },
            { path: 'pacientes/:id', component: PatientDetailPage },
            { path: '**', component: OtherPage },
          ],
          withComponentInputBinding(),
        ),
        { provide: PlatformLocation, useClass: BrowserPlatformLocation }, // historial y dirección reales, no simulados
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    signIn(userId);
    TestBed.inject(Router).setUpLocationChangeListener(); // en la aplicación lo hace el arranque
    harness = await RouterTestingHarness.create();
    await go(url);
  }

  function signIn(id = 1): void {
    TestBed.inject(SessionService).login({ username: 'usuario.prueba@example.test', password: 'no-real' }).subscribe();
    http.expectOne('/api/auth/login').flush(fakeUser({ id, permissions: ['patient:read'] }));
  }

  /** Responde la consulta pendiente y devuelve con qué criterios se hizo. */
  function answer(): string {
    const req = http.expectOne((r) => r.url === '/api/patients');
    const p = req.request.params;
    req.flush({ items: [ITEM], page: Number(p.get('page')), size: 20, totalElements: 60, totalPages: 3 });
    harness.detectChanges();
    urls.push(location.href);
    return `${p.get('q') ?? ''}|${p.get('status')}|${p.get('page')}`;
  }

  async function go(url: string): Promise<void> {
    await harness.navigateByUrl(url);
    urls.push(location.href);
  }

  async function traverse(delta: number): Promise<void> {
    const arrived = navigation();
    TestBed.inject(Location).historyGo(delta);
    await arrived;
    await settle();
  }

  function navigation(): Promise<void> {
    return new Promise<void>((resolve) => {
      const done = (e: unknown) => e instanceof NavigationEnd || e instanceof NavigationSkipped;
      TestBed.inject(Router).events.pipe(filter(done), take(1)).subscribe(() => resolve());
    });
  }

  async function settle(): Promise<void> {
    await new Promise((resolve) => setTimeout(resolve));
    harness.detectChanges();
    urls.push(location.href);
    states.push(JSON.stringify(history.state));
  }

  const el = () => harness.routeNativeElement!;

  /** Pulsa un enlace real de la pantalla y espera a que termine la navegación. */
  async function follow(selector: string): Promise<void> {
    const arrived = navigation();
    el().querySelector<HTMLAnchorElement>(selector)!.click();
    await arrived;
    await settle();
  }

  const openPatient = () => follow('.row a.name');
  const backLink = () => follow('a[href$="/pacientes"]');

  /** Busca, filtra y pasa a la página 3. */
  async function searchAndPage(): Promise<void> {
    answer();
    const select = el().querySelector<HTMLSelectElement>('#patient-status')!;
    const input = el().querySelector<HTMLInputElement>('#patient-q')!;
    input.value = SECRET;
    input.dispatchEvent(new Event('input'));
    select.value = 'ALL';
    select.dispatchEvent(new Event('change'));
    expect(answer()).toBe('ejemplo|ALL|0');
    for (const page of [1, 2]) {
      Array.from(el().querySelectorAll('button')).find((b) => b.textContent?.includes('Siguiente'))!.click();
      expect(answer()).toBe(`ejemplo|ALL|${page}`);
    }
  }

  function type(text: string): void {
    const input = el().querySelector<HTMLInputElement>('#patient-q')!;
    input.value = text;
    input.dispatchEvent(new Event('input'));
    el().querySelector<HTMLSelectElement>('#patient-status')!.dispatchEvent(new Event('change')); // aplica sin esperar
  }

  beforeEach(() => {
    vi.stubGlobal('scrollTo', () => undefined); // jsdom no lo implementa
    localStorage.clear();
    sessionStorage.clear();
    history.replaceState(null, '', '/');
    window.name = '';
    urls = [];
    states = [];
    stored = [];
    const write = Storage.prototype.setItem;
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(function (this: Storage, key: string, value: string) {
      stored.push(`${key}=${value}`);
      write.call(this, key, value);
    });
  });
  afterEach(() => {
    window.dispatchEvent(new Event('pagehide')); // tampoco al salir de la página
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
    const personal = /ejemplo|otra búsqueda|0000001|ficticio|q=/i;
    expect(urls.length).toBeGreaterThan(1); // se revisó la dirección real
    expect(urls.map(decodeURIComponent).filter((u) => personal.test(u))).toEqual([]);
    expect(states.filter((s) => personal.test(s))).toEqual([]);
    expect(stored.filter((s) => personal.test(s))).toEqual([]);
    expect(sessionStorage.length).toBe(0);
    expect(document.cookie + window.name).not.toMatch(personal);
  });

  it('al volver con el enlace de la ficha conserva búsqueda, filtro, página y posición', async () => {
    await boot('/pacientes');
    await searchAndPage();
    const scrolled = vi.fn();
    vi.stubGlobal('scrollTo', scrolled);
    vi.stubGlobal('scrollY', 420);
    await openPatient();
    expect(location.pathname).toBe('/pacientes/p1');
    vi.stubGlobal('scrollY', 0);
    await backLink();
    expect(answer()).toBe('ejemplo|ALL|2');
    expect(scrolled).toHaveBeenCalledWith(0, 420);
    expect(el().querySelector<HTMLInputElement>('#patient-q')!.value).toBe('ejemplo');
    expect(el().querySelector<HTMLSelectElement>('#patient-status')!.value).toBe('ALL');
    expect(el().querySelector('sn-pager')!.textContent).toContain('Página 3 de 3');
    expect(location.pathname + location.search).toBe('/pacientes');
  });

  it('«Atrás» y «Adelante» conservan el contexto, y el enlace también después de ellos', async () => {
    await boot('/pacientes');
    await searchAndPage();
    await openPatient();
    await traverse(-1);
    expect(answer()).toBe('ejemplo|ALL|2');
    await traverse(1);
    expect(location.pathname).toBe('/pacientes/p1');
    await backLink();
    expect(answer()).toBe('ejemplo|ALL|2');
  });

  it('las pantallas internas del paciente siguen siendo el mismo recorrido', async () => {
    await boot('/pacientes');
    await searchAndPage();
    await openPatient();
    await go('/pacientes/p1/documentos');
    await go('/pacientes/p1');
    await backLink();
    expect(answer()).toBe('ejemplo|ALL|2');
  });

  it('cada ficha vuelve a la búsqueda que la abrió, no a la más reciente', async () => {
    await boot('/pacientes');
    await searchAndPage();
    await openPatient();
    await backLink();
    answer();
    type('otra búsqueda');
    expect(answer()).toBe('otra búsqueda|ALL|0');
    await traverse(-1); // la ficha abierta desde la primera búsqueda
    await backLink();
    expect(answer()).toBe('ejemplo|ALL|2');
  });

  it('si el navegador salta entre dos visitas y la lista no cambia, al volver se ve la misma búsqueda', async () => {
    await boot('/pacientes');
    await searchAndPage();
    await openPatient();
    await backLink();
    answer();
    type('otra búsqueda');
    answer();
    await traverse(-2); // misma dirección: Angular no recarga la pantalla
    http.expectNone((r) => r.url === '/api/patients');
    await openPatient();
    await traverse(-1);
    expect(answer()).toBe('otra búsqueda|ALL|0');
  });

  it('una ficha abierta desde el Panel vuelve a la lista limpia, con el enlace y con «Atrás»', async () => {
    await boot('/pacientes');
    await searchAndPage();
    await go('/panel');
    await go('/pacientes/p1');
    await backLink();
    expect(answer()).toBe('|ACTIVE|0');
    type('otra búsqueda');
    answer();
    await traverse(-1); // la misma ficha: la abrió el Panel, no esta búsqueda
    await backLink();
    expect(answer()).toBe('|ACTIVE|0');
  });

  it('salir a otro módulo descarta el contexto, también para «Atrás» y para la ficha ya abierta', async () => {
    await boot('/pacientes');
    await searchAndPage();
    await openPatient();
    await go('/agenda');
    await traverse(-1);
    await backLink();
    expect(answer()).toBe('|ACTIVE|0');
    await traverse(-1);
    await traverse(-1); // la primera visita, donde se hizo la búsqueda
    expect(answer()).toBe('|ACTIVE|0');
  });

  it('con acceso directo a una ficha la lista empieza limpia', async () => {
    await boot('/pacientes/p1');
    await backLink();
    expect(answer()).toBe('|ACTIVE|0');
  });

  it('una pestaña nueva, duplicada o recargada empieza de cero aunque el historial conserve la clave', async () => {
    await boot('/pacientes');
    await searchAndPage();
    await openPatient();
    expect(history.state).toMatchObject({ listaPacientes: expect.any(String) }); // así la copia el navegador al duplicar
    const copied = history.state as object;
    window.dispatchEvent(new Event('pagehide'));
    await boot('/pacientes/p1');
    history.replaceState({ ...copied, ...(history.state as object) }, '');
    await backLink();
    expect(answer()).toBe('|ACTIVE|0');
  });

  const endings: [string, () => void][] = [
    ['cierre manual', () => TestBed.inject(SessionLock).logout()],
    ['bloqueo desde otra pestaña', () => {
      localStorage.setItem(LOCK_KEY, 'manual');
      window.dispatchEvent(new StorageEvent('storage', { key: LOCK_KEY }));
    }],
    ['cinco minutos sin uso', () => {
      const now = Date.now();
      vi.spyOn(Date, 'now').mockReturnValue(now + IDLE_MS);
      window.dispatchEvent(new Event('pageshow')); // el navegador comprueba el plazo al volver a la página
    }],
    ['respuesta 401', () => {
      el().querySelector<HTMLSelectElement>('#patient-status')!.dispatchEvent(new Event('change'));
      http.expectOne((r) => r.url === '/api/patients').flush(null, { status: 401, statusText: 'Unauthorized' });
    }],
  ];
  it.each(endings)('%s: no queda nada, ni para la misma persona ni con «Atrás»', async (_name, end) => {
    await boot('/pacientes');
    await searchAndPage();
    const memory = (TestBed.inject(PatientListContext) as unknown as { views: Map<string, unknown> }).views;
    expect(memory.size).toBe(1);
    const arrived = navigation();
    end();
    expect(memory.size).toBe(0); // en el acto, sin esperar a que se abra el inicio de sesión
    await arrived;
    await settle();
    expect(TestBed.inject(SessionService).user()).toBeNull();
    expect(location.pathname).toBe('/login');
    http.match((r) => r.url === '/api/auth/logout').forEach((r) => r.flush(null));
    signIn();
    await traverse(-1);
    expect(answer()).toBe('|ACTIVE|0');
    await openPatient();
    await backLink();
    expect(answer()).toBe('|ACTIVE|0');
  });
});
