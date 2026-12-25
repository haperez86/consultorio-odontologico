import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signInWith } from '../../core/auth/testing';
import { PageResponse, PatientSummary } from './patient.models';
import { PatientListPage } from './patient-list.page';

const patient = (o: Partial<PatientSummary> = {}): PatientSummary => ({
  id: 'p1',
  firstName: 'Paciente',
  lastName: 'Prueba',
  documentType: 'CC',
  documentNumber: '0000001',
  phone: '3000000000',
  birthDate: '2000-01-31',
  age: 26,
  minor: false,
  needsRepresentative: false,
  status: 'ACTIVE',
  ...o,
});
const page = (items: PatientSummary[], totalPages = 1): PageResponse<PatientSummary> => ({
  items,
  page: 0,
  size: 20,
  totalElements: items.length,
  totalPages,
});

describe('PatientListPage', () => {
  let http: HttpTestingController;

  const names = (el: HTMLElement) => Array.from(el.querySelectorAll('.rows .name')).map((a) => a.textContent!.trim());
  const listRequest = () => http.expectOne((r) => r.url === '/api/patients');
  const type = (el: HTMLElement, value: string) => {
    const input = el.querySelector<HTMLInputElement>('#patient-q')!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
  };
  const choose = (el: HTMLElement, value: string) => {
    const select = document.querySelector<HTMLSelectElement>('#patient-status') ?? el.querySelector<HTMLSelectElement>('#patient-status')!;
    select.value = value;
    select.dispatchEvent(new Event('change'));
  };
  const button = (el: HTMLElement, text: string) => Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes(text));

  function setup(permissions = ['patient:read']) {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(PatientListPage);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const respond = (body: object, status = 200) => {
      http.expectOne((r) => r.url === '/api/patients').flush(body, { status, statusText: 'x' });
      fixture.detectChanges();
    };
    return { fixture, el, respond };
  }

  beforeEach(() => vi.stubGlobal('scrollTo', () => undefined)); // jsdom no lo implementa

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
    http.verify();
  });

  it('consulta activos por defecto y muestra una fila por paciente, con insignias solo para excepciones', () => {
    const { el, fixture } = setup();
    const req = listRequest();
    expect(req.request.params.get('status')).toBe('ACTIVE');
    expect(req.request.params.get('size')).toBe('20');
    expect(el.querySelector('sn-state')?.textContent).toContain('Cargando pacientes');
    req.flush(page([
      patient(),
      patient({ id: 'p2', firstName: 'Menor', needsRepresentative: true, minor: true, age: 1, phone: null }),
      patient({ id: 'p3', firstName: 'Antiguo', status: 'INACTIVE' }),
    ]));
    fixture.detectChanges();
    const rows = Array.from(el.querySelectorAll('.row'));
    expect(rows.length).toBe(3);
    expect(rows[0].textContent).toContain('CC 0000001');
    expect(rows[0].textContent).toContain('26 años');
    expect(rows.map((r) => Array.from(r.querySelectorAll('sn-status-badge')).map((b) => b.textContent!.trim()))).toEqual([[], ['Menor sin representante'], ['Inactivo']]);
    expect(rows[1].textContent).toMatch(/1 año(?!s)/);
    expect(rows[1].textContent).toContain('Sin teléfono');
    expect(el.textContent).not.toContain('2000'); // la fecha de nacimiento completa queda en la ficha
  });

  it('cada fila abre la ficha y el teléfono permite llamar', () => {
    const { el, respond } = setup();
    respond(page([patient()]));
    expect(el.querySelector('.name')!.getAttribute('href')).toBe('/pacientes/p1');
    const phone = el.querySelector('a.phone')!;
    expect(phone.getAttribute('href')).toBe('tel:3000000000');
    expect(phone.getAttribute('aria-label')).toBe('Llamar a Paciente Prueba: 3000000000');
  });

  it('la búsqueda espera, vuelve a la primera página y conserva los resultados mientras consulta', () => {
    vi.useFakeTimers();
    const { el, fixture, respond } = setup();
    respond(page([patient()]));
    type(el, 'ana');
    type(el, 'ana per ');
    http.expectNone((r) => r.url === '/api/patients');
    vi.advanceTimersByTime(300);
    const req = listRequest();
    expect(req.request.params.get('q')).toBe('ana per');
    expect(req.request.params.get('page')).toBe('0');
    fixture.detectChanges();
    expect(names(el)).toEqual(['Prueba, Paciente']);
    expect(el.querySelector('.results')!.getAttribute('aria-busy')).toBe('true');
    expect(el.querySelector('.summary')!.textContent).toBe('Buscando…');
    req.flush({ ...page([patient({ firstName: 'Ana' })]), totalElements: 4 });
    fixture.detectChanges();
    expect(names(el)).toEqual(['Prueba, Ana']);
    expect(el.querySelector('.summary')!.textContent).toBe('4 pacientes activos para «ana per»');
  });

  it('no repite consultas: espacios, volver al mismo texto o cambiar el filtro mientras se escribe', () => {
    vi.useFakeTimers();
    const { el, respond } = setup();
    respond(page([patient()]));
    type(el, ' ');
    vi.advanceTimersByTime(300);
    type(el, 'ana');
    type(el, '');
    vi.advanceTimersByTime(300);
    http.expectNone((r) => r.url === '/api/patients');
    type(el, 'ana');
    choose(el, 'ALL'); // aplica también lo ya escrito
    vi.advanceTimersByTime(300);
    const req = listRequest();
    expect(req.request.params.get('q')).toBe('ana');
    expect(req.request.params.get('status')).toBe('ALL');
    req.flush(page([]));
  });

  it('una respuesta atrasada no reemplaza a la búsqueda más reciente', () => {
    vi.useFakeTimers();
    const { el, respond } = setup();
    respond(page([]));
    type(el, 'a');
    vi.advanceTimersByTime(300);
    const old = listRequest();
    type(el, 'ab');
    vi.advanceTimersByTime(300);
    expect(old.cancelled).toBe(true);
    respond(page([patient({ firstName: 'Reciente' })]));
    expect(names(el)).toEqual(['Prueba, Reciente']);
  });

  it('limpia la búsqueda desde el campo y conserva el filtro', () => {
    vi.useFakeTimers();
    const { el, fixture, respond } = setup();
    respond(page([patient()]));
    expect(el.querySelector('.search__clear')).toBeNull();
    choose(el, 'INACTIVE');
    respond(page([patient()]));
    type(el, 'ana');
    vi.advanceTimersByTime(300);
    respond(page([patient()]));
    el.querySelector<HTMLButtonElement>('.search__clear')!.click();
    vi.advanceTimersByTime(300);
    const req = listRequest();
    expect(req.request.params.has('q')).toBe(false);
    expect(req.request.params.get('status')).toBe('INACTIVE');
    req.flush(page([patient()]));
    fixture.detectChanges();
    expect(el.querySelector<HTMLInputElement>('#patient-q')!.value).toBe('');
  });

  it('muestra el filtro aplicado, lo combina con la búsqueda y permite quitarlo', () => {
    vi.useFakeTimers();
    const { el, fixture, respond } = setup();
    respond(page([patient()]));
    expect(el.querySelector('.applied')).toBeNull();
    choose(el, 'INACTIVE');
    respond(page([patient({ status: 'INACTIVE' })]));
    expect(el.querySelector('.summary')!.textContent).toBe('1 paciente inactivo');
    type(el, 'ana');
    vi.advanceTimersByTime(300);
    const both = listRequest();
    expect([both.request.params.get('q'), both.request.params.get('status')]).toEqual(['ana', 'INACTIVE']);
    both.flush(page([patient()]));
    fixture.detectChanges();
    expect(el.querySelector('.applied')!.textContent).toContain('Estado: Inactivos');
    el.querySelector<HTMLButtonElement>('.applied')!.click();
    const req = listRequest();
    expect([req.request.params.get('q'), req.request.params.get('status')]).toEqual(['ana', 'ACTIVE']);
    req.flush(page([]));
    fixture.detectChanges();
    expect(el.querySelector('.applied')).toBeNull();
    expect(el.querySelector<HTMLSelectElement>('#patient-status')!.value).toBe('ACTIVE');
  });

  it('distingue la lista vacía, sin coincidencias y el error', () => {
    vi.useFakeTimers();
    const { el, fixture, respond } = setup(['patient:read', 'patient:write']);
    respond(page([]));
    expect(el.textContent).toContain('Aún no hay pacientes activos.');
    expect(el.querySelector('sn-state a')!.getAttribute('href')).toBe('/pacientes/nuevo');
    choose(el, 'INACTIVE');
    respond(page([]));
    expect(el.textContent).toContain('No hay pacientes inactivos.');
    type(el, 'zzz');
    vi.advanceTimersByTime(300);
    respond(page([]));
    expect(el.textContent).toContain('No hay coincidencias para «zzz» entre los inactivos.');
    button(el, 'Quitar búsqueda y filtros')!.click();
    respond({}, 500);
    expect(el.querySelector('[role="alert"]')).not.toBeNull();
    expect(el.querySelector('.rows')).toBeNull();
    button(el, 'Reintentar')!.click();
    fixture.detectChanges();
    respond(page([patient()]));
    expect(names(el).length).toBe(1);
  });

  it('pagina con Siguiente y, si la página dejó de existir, muestra la última', () => {
    const { el, fixture, respond } = setup();
    respond(page([patient()], 3));
    button(el, 'Siguiente')!.click();
    fixture.detectChanges();
    const req = listRequest();
    expect(req.request.params.get('page')).toBe('1');
    req.flush({ items: [], page: 1, size: 20, totalElements: 5, totalPages: 1 });
    const last = listRequest();
    expect(last.request.params.get('page')).toBe('0');
    last.flush(page([patient()]));
  });

  it('en móvil el filtro queda tras «Filtros», que indica cuántos hay activos', () => {
    vi.stubGlobal('matchMedia', () => ({ matches: true, addEventListener: () => undefined, removeEventListener: () => undefined }));
    const { el, fixture, respond } = setup();
    respond(page([patient()]));
    expect(document.querySelector('#patient-status')).toBeNull();
    button(el, 'Filtros')!.click();
    fixture.detectChanges();
    choose(el, 'ALL');
    respond(page([patient()]));
    expect(button(el, 'Filtros')!.textContent).toContain('(1)');
  });

  it.each([
    ['ADMIN', ['patient:read', 'patient:write', 'patient:deactivate'], true],
    ['ASSISTANT', ['patient:read', 'patient:write'], true],
    ['DENTIST', ['patient:read', 'clinical:read'], false],
  ])('%s: todos abren la ficha; crear depende de patient:write', (_role, permissions, canCreate) => {
    const { el, respond } = setup(permissions);
    respond(page([patient()]));
    expect(!!el.querySelector('a[href="/pacientes/nuevo"]')).toBe(canCreate);
    expect(el.querySelector('.name')!.getAttribute('href')).toBe('/pacientes/p1');
    expect(el.textContent).not.toMatch(/Desactivar|Editar/);
  });
});
