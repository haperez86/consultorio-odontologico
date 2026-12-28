import { HttpInterceptorFn, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { authInterceptor } from '../../core/auth/auth.interceptor';
import { SessionService } from '../../core/auth/session.service';
import { IS_USER_EVENT } from '../../core/auth/user-activity.service';
import { signInWith } from '../../core/auth/testing';
import { AppointmentResponse, ConfirmationResponse, DashboardAppointment, DashboardResponse } from '../agenda/agenda.models';
import { fakeAppointment } from '../agenda/testing';
import { DashboardPage } from './dashboard.page';

const APPT = { id: 'a1', startsAt: '2026-12-11T13:00:00Z', endsAt: '2026-12-11T13:30:00Z', patientName: 'Paciente Prueba', serviceName: 'Limpieza de prueba', status: 'CONFIRMADA', reminderStatus: 'SCHEDULED' };

const ALL = ['dashboard:read', 'appointment:read', 'appointment:write', 'appointment:attend', 'patient:read'];

function item(overrides: Partial<DashboardAppointment>): DashboardAppointment {
  return { ...(APPT as DashboardAppointment), ...overrides };
}

function withResponse(id: string, confirmation: Partial<ConfirmationResponse>, overrides: Partial<AppointmentResponse> = {}): AppointmentResponse {
  return fakeAppointment({ id, status: 'PENDIENTE_CONFIRMACION', confirmation: { statusReason: null, overdue: false, ...confirmation } as ConfirmationResponse, ...overrides });
}

function data(overrides: Partial<DashboardResponse> = {}): DashboardResponse {
  return {
    date: '2026-12-11',
    timezone: 'America/Bogota',
    today: { total: 1, byStatus: { CONFIRMADA: 1 }, appointments: [APPT as never], next: APPT as never },
    pendingConfirmation: { count: 1, items: [{ ...APPT, id: 'a2', status: 'PENDIENTE_CONFIRMACION' } as never] },
    remindersBlocked: 2,
    minorsWithoutRepresentative: 3,
    documentsAwaitingSignature: null,
    activeTreatments: null,
    outstandingBalance: null,
    ...overrides,
  };
}

describe('DashboardPage', () => {
  let http: HttpTestingController;
  let interceptors: HttpInterceptorFn[] = [];

  function setup(permissions: string[], ver?: string) {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(withInterceptors(interceptors)), provideHttpClientTesting(), { provide: IS_USER_EVENT, useValue: () => true }],
    });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(DashboardPage);
    fixture.componentRef.setInput('ver', ver);
    fixture.detectChanges();
    http.match('/api/public/branding').forEach((r) => r.flush({ clinicName: 'Consultorio de Prueba', productName: 'X' }));
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  /** Carga el panel completo: primero la jornada y después las respuestas de los pacientes. */
  function open(d: DashboardResponse, followUp: AppointmentResponse[] = [], permissions = ALL) {
    const page = setup(permissions);
    http.expectOne('/api/dashboard').flush(d);
    http.expectOne((q) => q.url === '/api/appointments').flush(followUp);
    page.fixture.detectChanges();
    return page;
  }

  const caseTitles = (el: HTMLElement) => Array.from(el.querySelectorAll('.group')).map((h) => h.textContent?.replace(/\s+/g, ' ').trim());

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-11T12:00:00Z')); // 07:00 en el consultorio
  });
  afterEach(() => {
    vi.useRealTimers();
    interceptors = [];
    http.verify();
  });

  it('muestra la jornada con enlaces a cada cita', () => {
    const { fixture, el } = setup(['dashboard:read', 'appointment:read', 'appointment:write', 'patient:read', 'patient:write']);
    http.expectOne('/api/dashboard').flush(data());
    http.expectOne((q) => q.url === '/api/appointments').flush([]);
    fixture.detectChanges();
    expect(el.textContent).toContain('Citas de hoy');
    expect(el.textContent).toContain('08:00 – 08:30');
    expect(el.querySelectorAll('a[href="/citas/a1"]').length).toBe(2); // hoy + próxima
    expect(el.textContent).toContain('Recordatorios bloqueados');
    expect(el.textContent).toContain('Menores sin representante');
    expect(el.querySelector('a[href="/agenda/nueva"]')).not.toBeNull();
    expect(el.querySelector('a[href="/pacientes"]')).not.toBeNull();
    expect(el.textContent).not.toContain('Sonrisa');
  });

  it('oculta menores sin representante si el valor es null y alertas en cero', () => {
    const { fixture, el } = setup(['dashboard:read']);
    http.expectOne('/api/dashboard').flush(data({ minorsWithoutRepresentative: null, remindersBlocked: 0 }));
    fixture.detectChanges();
    expect(el.textContent).not.toContain('Menores sin representante');
    expect(el.textContent).not.toContain('Recordatorios bloqueados');
    expect(el.querySelector('a[href="/agenda/nueva"]')).toBeNull();
  });

  it('muestra las cifras de seguimiento que el rol puede ver, también en cero, y oculta las demás', () => {
    const { fixture, el } = setup(['dashboard:read']);
    http.expectOne('/api/dashboard').flush(data({ documentsAwaitingSignature: 2, activeTreatments: 0, outstandingBalance: '150000.00' }));
    fixture.detectChanges();
    const section = el.querySelector('[aria-labelledby="dash-figures"]')!.textContent!.replace(/\s+/g, ' ');
    expect(section).toMatch(/Documentos por firmar\s*2/);
    expect(section).toMatch(/Tratamientos en curso\s*0/);
    expect(section).toContain('Saldo por cobrar');
    expect(section).toContain('150.000');
  });

  it('sin permisos sobre esos módulos no hay sección de seguimiento', () => {
    const { fixture, el } = setup(['dashboard:read']);
    http.expectOne('/api/dashboard').flush(data());
    fixture.detectChanges();
    expect(el.querySelector('[aria-labelledby="dash-figures"]')).toBeNull();
  });

  it('estado vacío del día', () => {
    const { fixture, el } = setup(['dashboard:read']);
    http.expectOne('/api/dashboard').flush(data({ today: { total: 0, byStatus: {}, appointments: [], next: null } }));
    fixture.detectChanges();
    expect(el.textContent).toContain('No hay citas programadas para hoy.');
    expect(el.textContent).toContain('No hay más citas hoy.');
  });

  it('error con reintento', () => {
    const { fixture, el } = setup(['dashboard:read']);
    http.expectOne('/api/dashboard').flush(null, { status: 500, statusText: 'Server Error' });
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')).not.toBeNull();
    (el.querySelector('sn-state button') as HTMLElement).click();
    http.expectOne('/api/dashboard').flush(data());
  });

  it('sin dashboard:read no consulta el panel y solo ofrece accesos', () => {
    const { el } = setup(['patient:read']);
    http.expectNone('/api/dashboard');
    expect(el.querySelector('a[href="/pacientes"]')).not.toBeNull();
  });

  it('resume la jornada con los cuatro indicadores del backend', () => {
    const { el } = open(data({ today: { total: 7, byStatus: { EN_RECEPCION: 2, EN_ATENCION: 1, COMPLETADA: 3, CANCELADA: 1 }, appointments: [], next: null } }));
    expect(el.querySelector('h1')!.textContent).toContain('viernes, 11 de diciembre');
    expect(Array.from(el.querySelectorAll('.summary li')).map((li) => li.textContent?.trim())).toEqual(['7 citas hoy', '2 en recepción', '1 en atención', '3 completadas']);
  });

  it('consulta las respuestas de hoy y los seis días siguientes, y declara el alcance', () => {
    const { el } = setup(ALL);
    http.expectOne('/api/dashboard').flush(data());
    const req = http.expectOne((q) => q.url === '/api/appointments');
    expect(req.request.params.get('from')).toBe('2026-12-11T05:00:00Z');
    expect(req.request.params.get('to')).toBe('2026-12-18T05:00:00Z');
    req.flush([]);
    expect(el.textContent).not.toContain('error');
  });

  it('próxima cita: datos, respuesta del paciente y acción según el estado, que actualiza el panel', () => {
    const { fixture, el } = open(data(), [withResponse('a1', { status: 'CONFIRMADA' }, { status: 'CONFIRMADA' })]);
    const next = el.querySelector('.next')!;
    for (const text of ['08:00', 'Paciente Prueba', 'Limpieza de prueba · 30 min', 'Confirmada', 'Paciente confirmó']) {
      expect(next.textContent).toContain(text);
    }
    const button = next.querySelector('button')!;
    expect(button.textContent).toContain('Registrar llegada');
    button.click();
    const req = http.expectOne('/api/appointments/a1/transition');
    expect(req.request.body).toEqual({ to: 'EN_RECEPCION' });
    req.flush({});
    http.expectOne('/api/dashboard').flush(data({ today: { total: 1, byStatus: {}, appointments: [item({ status: 'EN_RECEPCION' })], next: item({ status: 'EN_RECEPCION' }) } }));
    http.expectOne((q) => q.url === '/api/appointments').flush([]);
    fixture.detectChanges();
    expect(el.querySelector('[role="status"]')!.textContent).toContain('En recepción');
    expect(el.querySelector('.next button')!.textContent).toContain('Iniciar atención');
  });

  it('próxima cita: si la acción falla lo informa y conserva la cita', () => {
    const { fixture, el } = open(data());
    el.querySelector<HTMLButtonElement>('.next button')!.click();
    http.expectOne('/api/appointments/a1/transition').flush(null, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(el.querySelector('.next [role="alert"]')).not.toBeNull();
    expect(el.querySelector('.next')!.textContent).toContain('Paciente Prueba');
  });

  it('próxima cita: sin permiso de escritura solo ofrece verla', () => {
    const { el } = open(data(), [], ['dashboard:read', 'appointment:read']);
    expect(el.querySelector('.next button')).toBeNull();
    expect(el.querySelector('.next a[href="/citas/a1"]')).not.toBeNull();
    expect(el.querySelector('a[href="/agenda/nueva"]')).toBeNull();
  });

  it('próxima cita: omite la que ya está en atención', () => {
    const now = item({ id: 'a1', status: 'EN_ATENCION' });
    const later = item({ id: 'a3', startsAt: '2026-12-11T15:00:00Z', endsAt: '2026-12-11T15:45:00Z', patientName: 'Paciente Siguiente' });
    const { el } = open(data({ today: { total: 2, byStatus: {}, appointments: [now, later], next: now } }));
    expect(el.querySelector('.next')!.textContent).toContain('Paciente Siguiente');
  });

  it('citas de hoy en orden, con las finalizadas plegadas pero contadas y accesibles', () => {
    const list = [
      item({ id: 'b2', startsAt: '2026-12-11T15:00:00Z', endsAt: '2026-12-11T15:30:00Z' }),
      item({ id: 'b1' }),
      item({ id: 'b3', status: 'NO_ASISTIO' }),
      item({ id: 'b4', status: 'CANCELADA' }),
    ];
    const { fixture, el } = open(data({ today: { total: 4, byStatus: {}, appointments: list, next: list[1] } }));
    const links = (selector: string) => Array.from(el.querySelectorAll(selector + ' sn-appointment-row a')).map((a) => a.getAttribute('href'));
    expect(links('ul[aria-label="Citas de hoy"]')).toEqual(['/citas/b1', '/citas/b2']);
    const toggle = el.querySelector<HTMLButtonElement>('.closed')!;
    expect(toggle.textContent).toContain('(2)');
    expect(toggle.textContent).toContain('No asistió: 1 · Cancelada: 1');
    expect(el.querySelector<HTMLElement>('#dash-closed')!.hidden).toBe(true);
    toggle.click();
    fixture.detectChanges();
    expect(toggle.getAttribute('aria-expanded')).toBe('true');
    expect(el.querySelector<HTMLElement>('#dash-closed')!.hidden).toBe(false);
    expect(links('#dash-closed')).toEqual(['/citas/b3', '/citas/b4']);
  });

  it('al volver desde un detalle conserva desplegado lo que indica la URL', () => {
    const page = setup(ALL, 'finalizadas');
    http.expectOne('/api/dashboard').flush(data({ today: { total: 1, byStatus: {}, appointments: [item({ status: 'COMPLETADA' })], next: null } }));
    http.expectOne((q) => q.url === '/api/appointments').flush([]);
    page.fixture.detectChanges();
    expect(page.el.querySelector<HTMLElement>('#dash-closed')!.hidden).toBe(false);
  });

  it('un rechazo no cambia el estado de la cita y se resuelve en su detalle', () => {
    const appt = item({ status: 'PENDIENTE_CONFIRMACION' });
    const { el } = open(data({ today: { total: 1, byStatus: {}, appointments: [appt], next: appt } }), [withResponse('a1', { status: 'RECHAZADA' })]);
    const row = el.querySelector('ul[aria-label="Citas de hoy"] sn-appointment-row')!;
    expect(row.querySelector('.status')!.textContent).toContain('Pendiente de confirmación');
    expect(row.querySelector('.response')!.textContent).toContain('Paciente rechazó');
    expect(el.querySelector('.next button')).toBeNull(); // sin «Confirmar cita» a quien avisó que no asistirá
    expect(el.querySelector('.next a')!.textContent).toContain('Resolver');
    expect(el.querySelector('.cases a[href="/citas/a1"]')!.textContent).toContain('Resolver');
  });

  it('agrupa los casos por urgencia y enlaza cada uno con su cita', () => {
    const { el } = open(data(), [
      withResponse('w1', { status: 'PENDIENTE' }),
      withResponse('n1', { status: 'SIN_CONTACTO', lastMessageBlockedReason: 'NO_PHONE' }, { patient: { id: 'p9', firstName: 'Sin', lastName: 'Teléfono' } }),
      withResponse('v1', { status: 'VENCIDA', statusReason: 'SIN_RESPUESTA' }, { startsAt: '2026-12-12T13:00:00Z', endsAt: '2026-12-12T13:30:00Z' }),
      withResponse('v2', { status: 'PENDIENTE', overdue: true }),
      withResponse('r1', { status: 'RECHAZADA' }, { status: 'CONFIRMADA' }),
      withResponse('ok', { status: 'CONFIRMADA' }),
      withResponse('x1', { status: 'RECHAZADA' }, { status: 'CANCELADA' }),
      withResponse('x2', { status: 'RECHAZADA' }, { startsAt: '2026-12-11T10:00:00Z', endsAt: '2026-12-11T10:30:00Z' }), // ya terminó
      fakeAppointment({ id: 'none' }),
    ]);
    expect(el.querySelector('.cases')!.textContent).toContain('Próximos 7 días');
    expect(caseTitles(el)).toEqual(['Rechazaron la cita 1', 'Sin respuesta, plazo vencido 2', 'Sin contacto 1', 'Esperando respuesta 1']);
    expect(Array.from(el.querySelectorAll('.case a[href^="/citas/"]')).map((a) => a.getAttribute('href'))).toEqual(['/citas/r1', '/citas/v2', '/citas/v1', '/citas/n1']);
    const [rejected, , expired, noContact] = Array.from(el.querySelectorAll('.case')).map((c) => c.textContent);
    expect(rejected).toContain('Hoy, 08:00');
    expect(rejected).toContain('Paciente rechazó');
    expect(rejected).toContain('Cita: Confirmada');
    expect(expired).toContain('Mañana, 08:00');
    expect(noContact).toContain('no tiene teléfono');
    expect(el.querySelector('.case a[href="/pacientes/p9"]')).not.toBeNull();
  });

  it('los que siguen en plazo se cuentan y se despliegan a pedido', () => {
    const { fixture, el } = open(data(), [withResponse('w1', { status: 'PENDIENTE' })]);
    expect(caseTitles(el)).toEqual(['Esperando respuesta 1']);
    expect(el.querySelector('.case')).toBeNull();
    el.querySelector<HTMLButtonElement>('.more')!.click();
    fixture.detectChanges();
    expect(el.querySelector('.case a')!.getAttribute('href')).toBe('/citas/w1');
  });

  it('una cita confirmada por el personal sale de «Por resolver», sin tocar la respuesta del paciente', () => {
    const appt = item({ status: 'CONFIRMADA' });
    const { el } = open(data({ today: { total: 1, byStatus: {}, appointments: [appt], next: appt } }), [
      withResponse('a1', { status: 'PENDIENTE', overdue: true }, { status: 'CONFIRMADA' }),
      withResponse('c2', { status: 'VENCIDA' }, { status: 'CONFIRMADA' }),
      withResponse('c3', { status: 'SIN_CONTACTO' }, { status: 'CONFIRMADA' }),
      withResponse('c4', { status: 'PENDIENTE' }, { status: 'CONFIRMADA' }),
      withResponse('c5', { status: 'PENDIENTE' }, { status: 'PROGRAMADA' }),
      withResponse('r1', { status: 'RECHAZADA' }, { status: 'CONFIRMADA' }),
    ]);
    expect(caseTitles(el)).toEqual(['Rechazaron la cita 1', 'Esperando respuesta 1']);
    const row = el.querySelector('ul[aria-label="Citas de hoy"] sn-appointment-row')!;
    expect(row.querySelector('.status')!.textContent).toContain('Confirmada');
    expect(row.querySelector('.response')!.textContent).toContain('Sin respuesta');
    expect(el.querySelector('.next')!.textContent).toContain('Sin respuesta');
  });

  it('con muchos casos muestra tres y permite ver el resto', () => {
    const { fixture, el } = open(data(), Array.from({ length: 5 }, (_, i) => withResponse('w' + i, { status: 'VENCIDA' })));
    expect(el.querySelectorAll('.case').length).toBe(3);
    const more = el.querySelector<HTMLButtonElement>('.cases .sn-btn--text')!;
    expect(more.textContent).toContain('Ver los 5');
    more.click();
    fixture.detectChanges();
    expect(el.querySelectorAll('.case').length).toBe(5);
  });

  it('si fallan las respuestas, la jornada sigue visible y se puede reintentar', () => {
    const { fixture, el } = setup(ALL);
    http.expectOne('/api/dashboard').flush(data());
    http.expectOne((q) => q.url === '/api/appointments').flush(null, { status: 500, statusText: 'Server Error' });
    fixture.detectChanges();
    expect(el.querySelector('.today')!.textContent).toContain('Paciente Prueba');
    el.querySelector<HTMLButtonElement>('.cases sn-state button')!.click();
    http.expectOne((q) => q.url === '/api/appointments').flush([]);
    fixture.detectChanges();
    expect(el.querySelector('.cases')!.textContent).toContain('No hay respuestas de pacientes por revisar.');
  });

  it('sin appointment:read no consulta citas, oculta «Por resolver» y no enlaza a páginas sin acceso', () => {
    const { fixture, el } = setup(['dashboard:read']);
    http.expectOne('/api/dashboard').flush(data());
    http.expectNone((q) => q.url === '/api/appointments');
    fixture.detectChanges();
    expect(el.querySelector('.cases')).toBeNull();
    expect(el.querySelector('[role="alert"]')).toBeNull();
    expect(el.querySelector('.today')!.textContent).toContain('Paciente Prueba');
    expect(el.querySelector('a[href^="/citas/"]')).toBeNull();
    expect(el.querySelector('a[href^="/agenda"]')).toBeNull();
  });

  describe('actualización automática', () => {
    let visibility: DocumentVisibilityState;
    const MINUTE = 60_000;

    beforeEach(() => {
      vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval', 'setTimeout', 'clearTimeout'] });
      vi.setSystemTime(new Date('2026-12-11T12:00:00Z'));
      visibility = 'visible';
      vi.spyOn(document, 'visibilityState', 'get').mockImplementation(() => visibility);
    });
    afterEach(() => vi.restoreAllMocks());

    const show = (state: DocumentVisibilityState) => {
      visibility = state;
      document.dispatchEvent(new Event('visibilitychange'));
    };
    const answer = (d = data(), list: AppointmentResponse[] = []) => {
      http.expectOne({ method: 'GET', url: '/api/dashboard' }).flush(d);
      http.expectOne((q) => q.method === 'GET' && q.url === '/api/appointments').flush(list);
    };
    const nothingAsked = () => http.expectNone(() => true);
    /** Con el interceptor real: es quien atiende la sesión vencida en toda la aplicación. */
    const openWithInterceptor = () => {
      interceptors = [authInterceptor];
      open(data());
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      return { session: TestBed.inject(SessionService), navigate };
    };

    it('consulta cada 60 segundos solo con GET y conserva la pantalla y lo desplegado', () => {
      const closed = item({ id: 'z1', status: 'COMPLETADA' });
      const day = data({ today: { total: 2, byStatus: {}, appointments: [item({}), closed], next: item({}) } });
      const { fixture, el } = open(day);
      el.querySelector<HTMLButtonElement>('.closed')!.click();
      fixture.detectChanges();
      const row = el.querySelector('ul[aria-label="Citas de hoy"] li sn-appointment-row');
      vi.advanceTimersByTime(MINUTE - 1);
      nothingAsked();
      vi.advanceTimersByTime(1);
      fixture.detectChanges();
      expect(el.querySelector('sn-state[kind="loading"]')).toBeNull();
      expect(el.querySelector('.today')!.textContent).toContain('Paciente Prueba');
      answer({ ...day, today: { ...day.today, byStatus: { EN_RECEPCION: 1 } } });
      fixture.detectChanges();
      expect(el.querySelector('.summary')!.textContent).toContain('1 en recepción');
      expect(el.querySelector('.sync')!.textContent).toContain('Actualizado a las 07:01');
      expect(el.querySelector('ul[aria-label="Citas de hoy"] li sn-appointment-row')).toBe(row);
      expect(el.querySelector<HTMLElement>('#dash-closed')!.hidden).toBe(false);
    });

    const act = (type = 'click', init = {}) => document.body.dispatchEvent(type === 'keydown' ? new KeyboardEvent(type, { bubbles: true, ...init }) : new Event(type, { bubbles: true }));

    it('con la pestaña oculta no consulta; volver no cuenta como interacción y espera una real', () => {
      open(data());
      show('hidden');
      vi.advanceTimersByTime(2 * MINUTE);
      nothingAsked();
      show('visible');
      window.dispatchEvent(new Event('focus'));
      vi.advanceTimersByTime(2 * MINUTE);
      nothingAsked();
      act();
      answer();
      vi.advanceTimersByTime(MINUTE);
      answer();
    });

    it('sigue consultando mientras hay interacción', () => {
      open(data());
      for (let minute = 1; minute <= 12; minute++) {
        act();
        vi.advanceTimersByTime(MINUTE);
        answer();
      }
    });

    it('a los 5 minutos sin interacción deja de consultar; ni sus consultas ni mover el ratón cuentan', () => {
      open(data());
      let asked = 0;
      for (let minute = 1; minute <= 60; minute++) {
        act('mousemove');
        act('pointermove');
        window.dispatchEvent(new Event('focus'));
        act('keydown', { key: 'Alt' });
        act('keydown', { key: 'a', repeat: true });
        vi.advanceTimersByTime(MINUTE);
        const requests = http.match('/api/dashboard');
        asked += requests.length;
        if (requests.length) {
          expect(minute).toBeLessThan(5);
          requests.forEach((q) => q.flush(data()));
          http.expectOne((q) => q.url === '/api/appointments').flush([]);
        }
      }
      expect(asked).toBe(4); // la última, a los 4 minutos: la sesión vence 30 minutos después
    });

    for (const [type, init] of [['click', {}], ['touchend', {}], ['wheel', {}], ['keydown', { key: 'a' }]] as const) {
      it(`tras la pausa, ${type} consulta una sola vez, conserva lo desplegado y reanuda el minuto`, () => {
        const day = data({ today: { total: 2, byStatus: {}, appointments: [item({}), item({ id: 'z1', status: 'COMPLETADA' })], next: item({}) } });
        const { fixture, el } = open(day);
        el.querySelector<HTMLButtonElement>('.closed')!.click();
        for (let minute = 1; minute < 5; minute++) {
          vi.advanceTimersByTime(MINUTE);
          answer(day);
        }
        vi.advanceTimersByTime(20 * MINUTE);
        nothingAsked();
        act(type, init);
        act(type, init);
        act();
        answer(day);
        nothingAsked();
        fixture.detectChanges();
        expect(el.querySelector<HTMLElement>('#dash-closed')!.hidden).toBe(false);
        vi.advanceTimersByTime(MINUTE - 1);
        nothingAsked();
        vi.advanceTimersByTime(1);
        answer(day);
      });
    }

    it('al cumplirse el plazo cancela la consulta en curso y no encadena la segunda', () => {
      open(data());
      vi.advanceTimersByTime(MINUTE);
      const slow = http.expectOne('/api/dashboard');
      vi.advanceTimersByTime(4 * MINUTE);
      expect(slow.cancelled).toBe(true);
      nothingAsked();
      act();
      answer();
    });

    it('si el equipo estuvo suspendido, no consulta al despertar', () => {
      open(data());
      vi.setSystemTime(Date.now() + 40 * MINUTE); // el reloj avanza sin que corran los temporizadores
      vi.advanceTimersByTime(MINUTE);
      nothingAsked();
    });

    it('no superpone consultas ni interrumpe una acción del usuario', () => {
      const { el, fixture } = open(data());
      vi.advanceTimersByTime(MINUTE);
      const slow = http.expectOne('/api/dashboard');
      vi.advanceTimersByTime(3 * MINUTE);
      nothingAsked();
      slow.flush(data());
      http.expectOne((q) => q.url === '/api/appointments').flush([]);
      fixture.detectChanges();
      el.querySelector<HTMLButtonElement>('.next button')!.click();
      const action = http.expectOne('/api/appointments/a1/transition');
      vi.advanceTimersByTime(2 * MINUTE);
      nothingAsked();
      action.flush({});
      answer();
    });

    it('si falla conserva los datos, lo avisa y se recupera en el siguiente intento', () => {
      const { fixture, el } = open(data(), [withResponse('r1', { status: 'RECHAZADA' })]);
      vi.advanceTimersByTime(MINUTE);
      http.expectOne('/api/dashboard').flush(null, { status: 500, statusText: 'Server Error' });
      fixture.detectChanges();
      expect(el.querySelector('.today')!.textContent).toContain('Paciente Prueba');
      expect(el.querySelector('[role="status"]')!.textContent).toContain('No se pudo actualizar. Datos de las 07:00.');
      vi.advanceTimersByTime(MINUTE);
      http.expectOne('/api/dashboard').flush(data());
      http.expectOne((q) => q.url === '/api/appointments').flush(null, { status: 500, statusText: 'Server Error' });
      fixture.detectChanges();
      expect(caseTitles(el)).toEqual(['Rechazaron la cita 1']);
      expect(el.querySelector('.sync')!.textContent).toContain('No se pudo actualizar');
      vi.advanceTimersByTime(MINUTE);
      answer();
      fixture.detectChanges();
      expect(el.querySelector('.sync')!.textContent).toContain('Actualizado');
    });

    it('al salir del panel deja de consultar y cancela lo que estuviera en curso', () => {
      const { fixture } = open(data());
      vi.advanceTimersByTime(MINUTE);
      const running = http.expectOne('/api/dashboard');
      fixture.destroy();
      expect(running.cancelled).toBe(true);
      vi.advanceTimersByTime(3 * MINUTE);
      show('visible');
      window.dispatchEvent(new Event('focus'));
      act();
      nothingAsked();
      expect(vi.getTimerCount()).toBe(0);
    });

    it('ante un 401 cierra la sesión local, va a /login y no vuelve a consultar', () => {
      const { session, navigate } = openWithInterceptor();
      vi.advanceTimersByTime(MINUTE);
      http.expectOne('/api/dashboard').flush(null, { status: 401, statusText: 'Unauthorized' });
      expect(session.isAuthenticated()).toBe(false);
      expect(navigate).toHaveBeenCalledExactlyOnceWith(['/login']);
      vi.advanceTimersByTime(3 * MINUTE);
      act();
      vi.advanceTimersByTime(20 * MINUTE);
      act();
      nothingAsked();
    });

    it('si la sesión venció durante la pausa, la primera interacción lleva a /login sin reintentar', () => {
      const { session, navigate } = openWithInterceptor();
      show('hidden');
      vi.advanceTimersByTime(4 * MINUTE); // a los 5 actúa antes el bloqueo global (session-lock.service.spec.ts)
      show('visible');
      act();
      http.expectOne('/api/dashboard').flush(null, { status: 401, statusText: 'Unauthorized' });
      act();
      vi.advanceTimersByTime(2 * MINUTE);
      nothingAsked();
      expect(session.isAuthenticated()).toBe(false);
      expect(navigate).toHaveBeenCalledExactlyOnceWith(['/login']);
    });

    it('sin dashboard:read nunca consulta', () => {
      setup(['patient:read']);
      vi.advanceTimersByTime(2 * MINUTE);
      nothingAsked();
    });
  });
});
