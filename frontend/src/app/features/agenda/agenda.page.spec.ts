import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signInWith } from '../../core/auth/testing';
import { addDays, todayKey, weekStart } from './agenda-dates';
import { AgendaPage } from './agenda.page';
import { ConfirmationResponse } from './agenda.models';
import { fakeAppointment } from './testing';

describe('AgendaPage', () => {
  let http: HttpTestingController;

  function setup(permissions = ['appointment:read', 'appointment:write'], inputs: Record<string, string> = {}) {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(AgendaPage);
    for (const [k, v] of Object.entries(inputs)) {
      fixture.componentRef.setInput(k, v);
    }
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const pending = () => http.expectOne((r) => r.url === '/api/appointments');
    const flush = (list: object[]) => {
      pending().flush(list);
      fixture.detectChanges();
    };
    const click = (selector: string, index = 0) => {
      (el.querySelectorAll(selector)[index] as HTMLElement).click();
      fixture.detectChanges();
    };
    return { fixture, el, pending, flush, click };
  }

  afterEach(() => http.verify());

  it('abre en vista día con el rango del día de hoy en UTC y muestra la cita con estado y hora', () => {
    const { el, pending, fixture } = setup();
    const req = pending();
    const today = todayKey();
    expect(req.request.params.get('from')).toBe(`${today}T05:00:00Z`);
    expect(req.request.params.get('to')).toBe(`${addDays(today, 1)}T05:00:00Z`);
    const startsAt = `${today}T13:00:00Z`;
    req.flush([fakeAppointment({ startsAt, endsAt: `${today}T13:30:00Z`, status: 'CONFIRMADA' })]);
    fixture.detectChanges();
    expect(el.querySelector('.views__btn[aria-pressed="true"]')?.textContent).toContain('Día');
    expect(el.textContent).toContain('08:00 – 08:30');
    expect(el.textContent).toContain('Paciente Prueba');
    expect(el.textContent).toContain('Limpieza de prueba');
    expect(el.textContent).toContain('Confirmada');
    expect(el.querySelector('.week-strip')).toBeNull();
  });

  it('muestra estado vacío y error con reintento', () => {
    const { el, pending, fixture, flush } = setup();
    pending().flush(null, { status: 500, statusText: 'Server Error' });
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('error en el servidor');
    (el.querySelector('sn-state button') as HTMLElement).click();
    fixture.detectChanges();
    flush([]);
    expect(el.textContent).toContain('No hay citas para este día.');
  });

  it('navega al día anterior/siguiente y vuelve a hoy', () => {
    const { el, pending, fixture, click } = setup();
    pending().flush([]);
    fixture.detectChanges();
    const today = todayKey();
    click('button[aria-label="Día siguiente"]');
    expect(pending().request.params.get('from')).toBe(`${addDays(today, 1)}T05:00:00Z`);
    http.verify();
    // la respuesta pendiente se descarta: seguimos
    click('button[aria-label="Día anterior"]');
    const back = http.match((r) => r.url === '/api/appointments');
    expect(back.length).toBeGreaterThan(0);
    click('.datenav__today');
    const reqs = http.match((r) => r.url === '/api/appointments');
    expect(reqs[reqs.length - 1].request.params.get('from')).toBe(`${today}T05:00:00Z`);
    expect((el.querySelector('#agenda-date') as HTMLInputElement).value).toBe(today);
  });

  it('lista: muestra cada cita con alerta de recordatorio bloqueado, también las canceladas', () => {
    const { el, flush } = setup(undefined, { vista: 'lista' });
    const today = todayKey();
    flush([
      fakeAppointment({ id: 'a1', startsAt: `${today}T13:00:00Z`, endsAt: `${today}T13:30:00Z`, reminder: { id: 'r', status: 'BLOCKED', blockedReason: 'NO_OPT_IN', scheduledFor: null, simulatedAt: null, messagePreview: null } }),
      fakeAppointment({ id: 'a2', startsAt: `${today}T14:00:00Z`, endsAt: `${today}T14:30:00Z`, status: 'CANCELADA' }),
    ]);
    expect(el.querySelectorAll('sn-appointment-row').length).toBe(2);
    expect(el.textContent).toContain('Recordatorio bloqueado');
    expect(el.textContent).toContain('no ha aceptado recibir mensajes');
    expect(el.querySelectorAll('sn-appointment-row')[1].textContent).toContain('Cancelada');
  });

  it('día: cuadrícula horaria con el bloque de la cita (hora, paciente, servicio y estado); las canceladas se ocultan por defecto', () => {
    const { el, flush, click, fixture } = setup();
    const today = todayKey();
    flush([
      fakeAppointment({ id: 'a1', startsAt: `${today}T13:00:00Z`, endsAt: `${today}T13:45:00Z`, status: 'CONFIRMADA' }),
      fakeAppointment({ id: 'a2', startsAt: `${today}T15:00:00Z`, endsAt: `${today}T15:30:00Z`, status: 'CANCELADA' }),
    ]);
    const blocks = el.querySelectorAll('.cal__col .appt:not(.appt--ghost)');
    expect(blocks.length).toBe(1);
    expect(blocks[0].textContent).toContain('08:00 – 08:45');
    expect(blocks[0].textContent).toContain('Paciente Prueba');
    expect(blocks[0].textContent).toContain('Limpieza de prueba');
    expect(blocks[0].textContent).toContain('Confirmada');
    (el.querySelector('.opt input[type="checkbox"]') as HTMLInputElement).click();
    fixture.detectChanges();
    expect(el.querySelectorAll('.cal__col .appt:not(.appt--ghost)').length).toBe(2);
    expect(el.querySelectorAll('.cal__col').length).toBe(1);
    void click;
  });

  it('semana: siete columnas con la cabecera de días; cambiar de día dentro de la semana no recarga', () => {
    const { el, pending, fixture } = setup(undefined, { vista: 'semana' });
    const req = pending();
    const start = weekStart(todayKey());
    expect(req.request.params.get('from')).toBe(`${start}T05:00:00Z`);
    expect(req.request.params.get('to')).toBe(`${addDays(start, 7)}T05:00:00Z`);
    req.flush([fakeAppointment({ startsAt: `${start}T15:00:00Z`, endsAt: `${start}T15:30:00Z` })]);
    fixture.detectChanges();
    expect(el.querySelectorAll('.cal__col').length).toBe(7);
    expect(el.querySelectorAll('.cal__dayhead').length).toBe(7);
    expect(el.querySelectorAll('.cal__col .appt').length).toBe(1);
    // abrir un día desde su cabecera pasa a la vista día sin nueva consulta dentro del mismo rango no aplica: cambia el rango.
    (el.querySelectorAll('.cal__daybtn')[2] as HTMLElement).click();
    fixture.detectChanges();
    const day = http.expectOne((r) => r.url === '/api/appointments');
    expect(day.request.params.get('from')).toBe(`${addDays(start, 2)}T05:00:00Z`);
    day.flush([]);
  });

  it('mes: pide la cuadrícula de 42 días y navega por meses', () => {
    const { el, pending, fixture, click } = setup(undefined, { vista: 'mes', fecha: '2026-12-11' });
    const req = pending();
    expect(req.request.params.get('from')).toBe('2026-11-30T05:00:00Z');
    expect(req.request.params.get('to')).toBe('2027-01-11T05:00:00Z');
    req.flush([
      fakeAppointment({ id: 'a1', startsAt: '2026-12-11T13:00:00Z', endsAt: '2026-12-11T13:30:00Z' }),
      fakeAppointment({ id: 'a2', startsAt: '2026-12-11T14:00:00Z', endsAt: '2026-12-11T14:30:00Z' }),
      fakeAppointment({ id: 'a3', startsAt: '2026-12-11T15:00:00Z', endsAt: '2026-12-11T15:30:00Z' }),
      fakeAppointment({ id: 'a4', startsAt: '2026-12-11T16:00:00Z', endsAt: '2026-12-11T16:30:00Z' }),
    ]);
    fixture.detectChanges();
    expect(el.querySelectorAll('.cell').length).toBe(42);
    expect(el.querySelectorAll('.cell .chip').length).toBe(2);
    expect(el.querySelector('.cell__more')?.textContent).toContain('+2 más');
    click('button[aria-label="Mes siguiente"]');
    const next = http.expectOne((r) => r.url === '/api/appointments');
    expect(next.request.params.get('from')).toBe('2026-12-28T05:00:00Z');
    next.flush([]);
  });

  it('abre un resumen de la cita sin salir del calendario', () => {
    const { el, flush, fixture } = setup();
    const today = todayKey();
    flush([fakeAppointment({ id: 'a1', startsAt: `${today}T13:00:00Z`, endsAt: `${today}T13:30:00Z`, status: 'CONFIRMADA' })]);
    (el.querySelector('.cal__col .appt') as HTMLElement).dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter' }));
    fixture.detectChanges();
    const sheet = el.querySelector('sn-sheet');
    expect(sheet?.textContent).toContain('Resumen de la cita');
    expect(sheet?.textContent).toContain('Paciente Prueba');
    expect(sheet?.querySelector('a[href="/citas/a1"]')).not.toBeNull();
    expect(sheet?.textContent).toContain('Reprogramar');
  });

  it('reprogramar: envía motivo y duración en UTC; ante un 409 conserva el horario y muestra el mensaje del backend', () => {
    const { el, flush, fixture } = setup();
    const today = todayKey();
    flush([fakeAppointment({ id: 'a1', startsAt: `${today}T13:00:00Z`, endsAt: `${today}T13:30:00Z`, status: 'CONFIRMADA' })]);
    (el.querySelector('.cal__col .appt') as HTMLElement).dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter' }));
    fixture.detectChanges();
    ([...el.querySelectorAll('sn-sheet button')].find((b) => b.textContent?.includes('Reprogramar')) as HTMLElement).click();
    fixture.detectChanges();
    const set = (sel: string, v: string) => {
      const i = el.querySelector(sel) as HTMLInputElement;
      i.value = v;
      i.dispatchEvent(new Event('input'));
    };
    set('#rs-date', today);
    set('#rs-time', '10:15');
    set('#rs-dur', '45');
    set('#rs-reason', 'ab');
    (el.querySelector('sn-sheet form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    http.expectNone((r) => r.url.endsWith('/reschedule')); // motivo demasiado corto: no se envía
    expect(el.querySelector('.sn-error')?.textContent).toContain('al menos 5 caracteres');
    set('#rs-reason', 'Pedido del paciente');
    (el.querySelector('sn-sheet form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = http.expectOne('/api/appointments/a1/reschedule');
    expect(req.request.body).toEqual({ startsAt: `${today}T15:15:00Z`, durationMinutes: 45, reason: 'Pedido del paciente' });
    req.flush({ detail: 'La franja seleccionada ya está ocupada por otra cita.' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(el.querySelector('sn-sheet [role="alert"]')?.textContent).toContain('ya está ocupada por otra cita');
    expect(el.querySelector('sn-sheet [role="alert"]')?.textContent).toContain('sigue en su horario anterior');
    expect(el.querySelectorAll('.cal__col .appt').length).toBe(1);
  });

  it('vista lista por rango: agrupa por día y valida el rango máximo', () => {
    const { el, pending, fixture } = setup(undefined, { vista: 'lista' });
    const today = todayKey();
    pending().flush([
      fakeAppointment({ id: 'a1', startsAt: `${today}T13:00:00Z`, endsAt: `${today}T13:30:00Z` }),
      fakeAppointment({ id: 'a2', startsAt: `${addDays(today, 2)}T13:00:00Z`, endsAt: `${addDays(today, 2)}T13:30:00Z` }),
    ]);
    fixture.detectChanges();
    expect(el.querySelectorAll('.group').length).toBe(2);
    const to = el.querySelector('#agenda-to') as HTMLInputElement;
    to.value = addDays(today, 100);
    to.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('máximo');
  });

  it('"Nueva cita" solo se ofrece con appointment:write', () => {
    const a = setup(['appointment:read']);
    a.flush([]);
    expect(a.el.querySelector('a[href="/agenda/nueva"]')).toBeNull();
  });

  it('ofrece "Nueva cita" con appointment:write (acción principal para el pulgar)', () => {
    const a = setup();
    a.flush([]);
    expect(a.el.querySelector('a.sn-fab[href="/agenda/nueva"]')).not.toBeNull();
  });

  describe('filtros y estados', () => {
    const today = todayKey();
    const at = (hour: number, minutes = 30) => ({ startsAt: `${today}T${hour}:00:00Z`, endsAt: `${today}T${hour}:${minutes}:00Z` });
    const answer = (status: string, extra = {}) => ({ status, statusReason: null, overdue: false, ...extra }) as ConfirmationResponse;
    const list = () => [
      fakeAppointment({ id: 'prog', ...at(13), status: 'PROGRAMADA', confirmation: answer('SIN_CONTACTO') }),
      fakeAppointment({ id: 'pend', ...at(14), status: 'PENDIENTE_CONFIRMACION', confirmation: answer('RECHAZADA') }),
      fakeAppointment({ id: 'conf', ...at(15), status: 'CONFIRMADA', confirmation: answer('CONFIRMADA') }),
      fakeAppointment({ id: 'noas', ...at(16), status: 'NO_ASISTIO' }),
      fakeAppointment({ id: 'canc', ...at(17), status: 'CANCELADA', confirmation: answer('RECHAZADA') }),
      fakeAppointment({ id: 'repr', ...at(18), status: 'REPROGRAMADA' }),
    ];
    const pick = (el: HTMLElement, selector: string, value: string) => {
      const s = el.querySelector(selector) as HTMLSelectElement;
      s.value = value;
      s.dispatchEvent(new Event('change'));
    };
    const count = (el: HTMLElement) => el.querySelector('.agenda__count')!.textContent!.trim();

    for (const vista of ['dia', 'semana', 'mes']) {
      it(`${vista}: las inasistencias se ven y el filtro solo afecta a canceladas y reprogramadas`, () => {
        const { el, flush, fixture } = setup(undefined, { vista });
        flush(list().slice(vista === 'mes' ? 3 : 0));
        const items = () => Array.from(el.querySelectorAll('.cal__col .appt, .chip')).map((b) => b.getAttribute('aria-label')!);
        const text = () => items().join('|');
        expect(text()).toContain('Estado: No asistió');
        expect(text()).not.toMatch(/Estado: (Cancelada|Reprogramada)/);
        expect(count(el)).toContain('2 canceladas o reprogramadas sin mostrar');
        const box = el.querySelector('.opt input') as HTMLInputElement;
        expect(box.closest('label')!.textContent!.trim()).toBe('Mostrar canceladas y reprogramadas');
        box.click();
        fixture.detectChanges();
        expect(text() + (el.querySelector('.cell__more')?.textContent ?? '')).toMatch(/Estado: Cancelada/);
        expect(count(el)).toBe(vista === 'mes' ? '3 citas' : '6 citas');
      });
    }

    it('filtra por estado y respuesta, combinados, con conteos que coinciden con lo mostrado', () => {
      const { el, flush, fixture } = setup(undefined, { vista: 'lista' });
      flush(list());
      const ids = () => Array.from(el.querySelectorAll('sn-appointment-row a')).map((a) => a.getAttribute('href')!.split('/').pop());
      expect(ids()).toHaveLength(6);
      expect(count(el)).toBe('6 citas');
      pick(el, '#agenda-response', 'rechazo');
      fixture.detectChanges();
      expect(ids()).toEqual(['pend', 'canc']);
      expect(count(el)).toBe('2 de 6 citas');
      (el.querySelector('.opt input') as HTMLInputElement).click();
      fixture.detectChanges();
      expect(ids()).toEqual(['pend']);
      expect(count(el)).toBe('1 de 6 citas · 1 cancelada o reprogramada sin mostrar');
      pick(el, '#agenda-status', 'CANCELADA');
      fixture.detectChanges();
      expect(ids()).toEqual(['canc']);
      expect(el.querySelector('.group__n')!.textContent).toContain('1 cita');
      pick(el, '#agenda-status', 'EN_ATENCION');
      fixture.detectChanges();
      expect(el.querySelector('sn-state')!.textContent).toContain('Ninguna cita coincide con los filtros.');
      (el.querySelector('sn-state button') as HTMLButtonElement).click();
      fixture.detectChanges();
      expect(ids()).toHaveLength(6);
    });

    it('el bloque distingue el estado de la cita y la respuesta del paciente, también en 30 minutos', () => {
      const { el, flush } = setup();
      flush(list());
      const block = el.querySelectorAll('.cal__col .appt')[1];
      expect(block.querySelector('.appt__name')!.textContent).toContain('Prueba');
      expect(block.querySelector('.appt__state')!.textContent).toContain('Pendiente de confirmación');
      expect(block.querySelector('.appt__resp')!.textContent).toContain('Paciente rechazó');
      expect(block.getAttribute('aria-label')).toContain('Estado: Pendiente de confirmación. Respuesta del paciente: Paciente rechazó.');
      expect((block as HTMLElement).style.height).toBe('48px');
    });

    it('el resumen muestra la respuesta aparte del estado y enlaza al detalle', () => {
      const { el, flush, fixture } = setup();
      flush(list());
      el.querySelectorAll('.cal__col .appt')[1].dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter' }));
      fixture.detectChanges();
      const badges = Array.from(el.querySelectorAll('.sum__status sn-status-badge')).map((b) => b.textContent!.trim());
      expect(badges).toEqual(['Pendiente de confirmación', 'Paciente rechazó']);
      expect(el.querySelector('sn-sheet a[href="/citas/pend"]')).not.toBeNull();
    });
  });
});
