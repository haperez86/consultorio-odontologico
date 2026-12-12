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

  afterEach(() => {
    vi.useRealTimers();
    http.verify();
  });

  it('consulta activos por defecto y renderiza tarjetas y tabla', () => {
    const { el, fixture } = setup();
    const req = http.expectOne((r) => r.url === '/api/patients');
    expect(req.request.params.get('status')).toBe('ACTIVE');
    expect(req.request.params.get('size')).toBe('20');
    req.flush(page([patient(), patient({ id: 'p2', firstName: 'Menor', needsRepresentative: true, minor: true, age: 8 })]));
    fixture.detectChanges();
    expect(el.querySelectorAll('ul.sn-cards > li').length).toBe(2);
    expect(el.querySelectorAll('table.sn-table tbody tr').length).toBe(2);
    expect(el.textContent).toContain('Menor sin representante');
    expect(el.textContent).toContain('31/01/2000');
  });

  it('estado vacío y error con reintento', () => {
    const { el, fixture, respond } = setup();
    respond(page([]));
    expect(el.textContent).toContain('No se encontraron pacientes');

    el.querySelector<HTMLSelectElement>('#patient-status')!.value = 'ALL';
    el.querySelector('#patient-status')!.dispatchEvent(new Event('change'));
    respond({}, 500);
    expect(el.querySelector('[role="alert"]')).not.toBeNull();
    el.querySelector<HTMLButtonElement>('sn-state button')!.click();
    fixture.detectChanges();
    respond(page([patient()]));
    expect(el.querySelectorAll('ul.sn-cards > li').length).toBe(1);
  });

  it('la búsqueda espera el debounce y reinicia la página', () => {
    vi.useFakeTimers();
    const { el, respond } = setup();
    respond(page([patient()]));
    const input = el.querySelector<HTMLInputElement>('#patient-q')!;
    input.value = 'ana';
    input.dispatchEvent(new Event('input'));
    input.value = 'ana per';
    input.dispatchEvent(new Event('input'));
    http.expectNone((r) => r.url === '/api/patients');
    vi.advanceTimersByTime(300);
    const req = http.expectOne((r) => r.url === '/api/patients');
    expect(req.request.params.get('q')).toBe('ana per');
    expect(req.request.params.get('page')).toBe('0');
    req.flush(page([]));
  });

  it('pagina con Siguiente', () => {
    const { el, fixture, respond } = setup();
    respond(page([patient()], 3));
    const next = Array.from(el.querySelectorAll<HTMLButtonElement>('sn-pager button')).find((b) => b.textContent?.includes('Siguiente'))!;
    next.click();
    fixture.detectChanges();
    const req = http.expectOne((r) => r.url === '/api/patients');
    expect(req.request.params.get('page')).toBe('1');
    req.flush(page([patient()], 3));
  });

  it('el botón Nuevo paciente solo aparece con patient:write', () => {
    const a = setup(['patient:read']);
    a.respond(page([]));
    expect(a.el.textContent).not.toContain('Nuevo paciente');
    TestBed.resetTestingModule();
    const b = setup(['patient:read', 'patient:write']);
    b.respond(page([]));
    expect(b.el.textContent).toContain('Nuevo paciente');
  });
});
