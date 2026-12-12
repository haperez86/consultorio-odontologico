import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AgendaApi, DashboardApi } from './agenda-api.service';

describe('AgendaApi', () => {
  let api: AgendaApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(AgendaApi);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('lista con from, to, status y patientId', () => {
    api.list({ from: '2026-12-11T05:00:00Z', to: '2026-12-12T05:00:00Z', status: 'CONFIRMADA', patientId: 'p1' }).subscribe();
    const req = http.expectOne((r) => r.url === '/api/appointments');
    expect(req.request.method).toBe('GET');
    expect(req.request.params.get('from')).toBe('2026-12-11T05:00:00Z');
    expect(req.request.params.get('to')).toBe('2026-12-12T05:00:00Z');
    expect(req.request.params.get('status')).toBe('CONFIRMADA');
    expect(req.request.params.get('patientId')).toBe('p1');
    req.flush([]);
  });

  it('omite status y patientId cuando no se indican', () => {
    api.list({ from: 'a', to: 'b' }).subscribe();
    const req = http.expectOne((r) => r.url === '/api/appointments');
    expect(req.request.params.has('status')).toBe(false);
    expect(req.request.params.has('patientId')).toBe(false);
    req.flush([]);
  });

  it('obtiene el detalle y crea la cita', () => {
    api.get('a1').subscribe();
    http.expectOne('/api/appointments/a1').flush({});
    api.create({ patientId: 'p1', reason: 'Control', startsAt: '2026-12-11T13:00:00Z', durationMinutes: 30 }).subscribe();
    const req = http.expectOne('/api/appointments');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ patientId: 'p1', reason: 'Control', startsAt: '2026-12-11T13:00:00Z', durationMinutes: 30 });
    req.flush({});
  });

  it('transición, reprogramación y simulación usan sus rutas', () => {
    api.transition('a1', { to: 'CANCELADA', reason: 'Motivo de prueba' }).subscribe();
    const t = http.expectOne('/api/appointments/a1/transition');
    expect(t.request.method).toBe('POST');
    expect(t.request.body).toEqual({ to: 'CANCELADA', reason: 'Motivo de prueba' });
    t.flush({});

    api.reschedule('a1', { startsAt: '2026-12-12T13:00:00Z', reason: 'Cambio de prueba' }).subscribe();
    const r = http.expectOne('/api/appointments/a1/reschedule');
    expect(r.request.body).toEqual({ startsAt: '2026-12-12T13:00:00Z', reason: 'Cambio de prueba' });
    r.flush({});

    api.simulateReminder('a1').subscribe();
    const s = http.expectOne('/api/appointments/a1/reminder/simulate');
    expect(s.request.method).toBe('POST');
    s.flush({});
  });
});

describe('DashboardApi', () => {
  it('consulta GET /api/dashboard', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const http = TestBed.inject(HttpTestingController);
    TestBed.inject(DashboardApi).get().subscribe();
    const req = http.expectOne('/api/dashboard');
    expect(req.request.method).toBe('GET');
    req.flush({});
    http.verify();
  });
});
