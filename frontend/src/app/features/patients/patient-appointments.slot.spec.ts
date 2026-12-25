import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signInWith } from '../../core/auth/testing';
import { AppointmentResponse, AppointmentStatus } from '../agenda/agenda.models';
import { fakeAppointment } from '../agenda/testing';
import { PatientAppointmentsSlot } from './patient-appointments.slot';

/** Hora de Bogotá del 11/12/2026. */
const at = (time: string, day = '11') => `2026-12-${day}T${time}:00-05:00`;
const appt = (id: string, from: string, to: string, status: AppointmentStatus, extra: Partial<AppointmentResponse> = {}) =>
  fakeAppointment({ id, startsAt: from, endsAt: to, status, ...extra });

describe('PatientAppointmentsSlot', () => {
  let http: HttpTestingController;

  function setup(permissions: string[]) {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(PatientAppointmentsSlot);
    fixture.componentRef.setInput('patientId', 'p1');
    fixture.detectChanges();
    const reqs = http.match((r) => r.url === '/api/appointments');
    expect(reqs.length).toBe(2);
    reqs.forEach((r) => expect(r.request.params.get('patientId')).toBe('p1'));
    const el = fixture.nativeElement as HTMLElement;
    const show = (ahead: AppointmentResponse[], behind: AppointmentResponse[] = []) => {
      reqs[0].flush(ahead);
      reqs[1].flush(behind);
      fixture.detectChanges();
    };
    const ids = (selector: string) =>
      Array.from(el.querySelectorAll<HTMLAnchorElement>(`${selector} a[href^="/citas/"]`)).map((a) => a.getAttribute('href')!.slice('/citas/'.length));
    const button = (text: string) => Array.from(el.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent!.includes(text));
    return { fixture, el, reqs, show, ids, button };
  }
  const NEXT = '.next';
  const LATER = '[aria-label="Citas siguientes"]';
  const PAST = '[aria-label="Citas anteriores y canceladas"]';

  beforeEach(() => vi.useFakeTimers({ toFake: ['Date'], now: new Date(at('13:20')) }));
  afterEach(() => {
    vi.useRealTimers();
    http.verify();
  });

  it('lista próximas y recientes con acceso a cada cita, sin repetir el nombre del paciente', () => {
    const { el, show, ids } = setup(['appointment:read', 'appointment:write']);
    show([appt('a1', at('15:00'), at('15:30'), 'PROGRAMADA')], [appt('a0', at('08:00', '10'), at('08:30', '10'), 'COMPLETADA')]);
    expect(ids(NEXT)).toEqual(['a1']);
    expect(ids(PAST)).toEqual(['a0']);
    expect(el.textContent).not.toContain('Paciente Prueba'); // la ficha ya identifica al paciente
  });

  it('destaca la próxima cita y nunca una terminada, cancelada, reprogramada o con la hora vencida', () => {
    const { el, show, ids } = setup(['appointment:read']);
    show([
      appt('completada', at('08:00'), at('08:30'), 'COMPLETADA'),
      appt('vencida', at('09:00'), at('09:30'), 'PROGRAMADA'),
      appt('ausente', at('10:00'), at('10:30'), 'NO_ASISTIO'),
      appt('cancelada', at('14:00'), at('14:30'), 'CANCELADA'),
      appt('movida', at('15:00'), at('15:30'), 'REPROGRAMADA'),
      appt('despues', at('09:00', '20'), at('09:30', '20'), 'CONFIRMADA'),
      appt('proxima', at('16:00', '12'), at('16:30', '12'), 'PROGRAMADA'),
    ]);
    expect(ids(NEXT)).toEqual(['proxima']);
    expect(el.querySelector(NEXT)!.textContent).toContain('Próxima cita');
    expect(el.querySelector(NEXT)!.textContent).toContain('Mañana, sábado, 12 de diciembre');
    expect(el.querySelector(NEXT)!.textContent).toContain('16:00 – 16:30');
    expect(ids(LATER)).toEqual(['despues']);
    expect(ids(PAST)).toEqual(['movida', 'cancelada', 'ausente']); // la más reciente primero; el resto, tras el botón
  });

  it('si el paciente ya está en el consultorio, muestra la cita en curso aunque se haya pasado la hora', () => {
    const { el, show, ids } = setup(['appointment:read']);
    show([appt('curso', at('12:00'), at('12:30'), 'EN_ATENCION'), appt('otra', at('16:00'), at('16:30'), 'PROGRAMADA')]);
    expect(ids(NEXT)).toEqual(['curso']);
    expect(el.querySelector(NEXT)!.textContent).toContain('Cita en curso');
    expect(ids(LATER)).toEqual(['otra']);
  });

  it('muestra por separado el estado de la cita y la respuesta del paciente', () => {
    const { el, show } = setup(['appointment:read']);
    const answer = { status: 'CONFIRMADA' } as AppointmentResponse['confirmation'];
    show([appt('a1', at('16:00'), at('16:30'), 'PENDIENTE_CONFIRMACION', { confirmation: answer })]);
    expect(el.querySelector('.status')!.textContent).toContain('Estado: Pendiente de confirmación');
    expect(el.querySelector('.status')!.textContent).not.toContain('Paciente confirmó');
    expect(el.querySelector('.response')!.textContent).toContain('Respuesta del paciente: Paciente confirmó');
  });

  it('las listas largas muestran tres citas y el resto al pedirlo', () => {
    const { fixture, show, ids, button } = setup(['appointment:read']);
    const day = (n: number) => String(n).padStart(2, '0');
    show(
      [12, 13, 14, 15, 16].map((n) => appt(`f${n}`, at('09:00', day(n)), at('09:30', day(n)), 'PROGRAMADA')),
      [1, 2, 3, 4].map((n) => appt(`p${n}`, at('09:00', day(n)), at('09:30', day(n)), 'COMPLETADA')),
    );
    expect(ids(LATER)).toEqual(['f13', 'f14', 'f15']);
    expect(ids(PAST)).toEqual(['p4', 'p3', 'p2']);
    button('Ver las 4 siguientes')!.click();
    button('Ver las 4 anteriores')!.click();
    fixture.detectChanges();
    expect(ids(LATER)).toEqual(['f13', 'f14', 'f15', 'f16']);
    expect(ids(PAST)).toEqual(['p4', 'p3', 'p2', 'p1']);
    expect(button('Ver las')).toBeUndefined();
  });

  it('estado vacío', () => {
    const { el, show } = setup(['appointment:read']);
    show([]);
    expect(el.textContent).toContain('no tiene citas');
    expect(el.querySelector('a[href^="/agenda/nueva"]')).toBeNull();
  });

  it('error con reintento', () => {
    const { fixture, el, reqs } = setup(['appointment:read']);
    reqs[0].flush(null, { status: 500, statusText: 'Server Error' });
    reqs[1].flush([]);
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')).not.toBeNull();
    el.querySelector<HTMLButtonElement>('sn-state button')!.click();
    fixture.detectChanges();
    expect(el.textContent).toContain('Cargando citas');
    http.match((r) => r.url === '/api/appointments').forEach((r) => r.flush([]));
    fixture.detectChanges();
    expect(el.textContent).toContain('no tiene citas');
  });
});
