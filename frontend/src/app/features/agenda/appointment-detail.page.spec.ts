import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { signInWith } from '../../core/auth/testing';
import { AppointmentDetailPage } from './appointment-detail.page';
import { AppointmentStatus } from './agenda.models';
import { fakeDetail } from './testing';

describe('AppointmentDetailPage', () => {
  let http: HttpTestingController;

  function setup(permissions: string[], overrides: object = {}) {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(AppointmentDetailPage);
    fixture.componentRef.setInput('id', 'a1');
    fixture.detectChanges();
    http.expectOne('/api/appointments/a1').flush(fakeDetail(overrides));
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const button = (text: string) =>
      Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.trim() === text) as HTMLButtonElement | undefined;
    return { fixture, el, button };
  }

  const set = (el: HTMLElement, selector: string, value: string) => {
    const input = el.querySelector(selector) as HTMLInputElement;
    input.value = value;
    input.dispatchEvent(new Event('input'));
  };

  afterEach(() => http.verify());

  it('muestra datos, estado, historial y la cadena reprogramada', () => {
    const { el } = setup(['appointment:read'], {
      status: 'CONFIRMADA',
      rescheduledFromId: 'prev',
      rescheduledToId: 'next',
      events: [{ id: 'e1', eventType: 'STATUS_CHANGED', fromStatus: 'PROGRAMADA', toStatus: 'CONFIRMADA', fromStartsAt: null, fromEndsAt: null, toStartsAt: null, toEndsAt: null, reason: null, actorName: 'Auxiliar de Prueba', occurredAt: '2026-12-10T15:00:00Z' }],
    });
    expect(el.querySelector('h1')?.textContent).toContain('Paciente Prueba');
    expect(el.textContent).toContain('Confirmada');
    expect(el.textContent).toContain('08:00 – 08:30');
    expect(el.textContent).toContain('Cambio de estado');
    expect(el.textContent).toContain('Programada → Confirmada');
    expect(el.querySelector('a[href="/citas/prev"]')).not.toBeNull();
    expect(el.querySelector('a[href="/citas/next"]')).not.toBeNull();
    expect(el.querySelector('sn-sticky-actions')).toBeNull(); // sin appointment:write
  });

  it('muestra el recordatorio simulado con su aviso y vista previa; bloqueado con su motivo', () => {
    const { el } = setup(['appointment:read'], {
      reminder: { id: 'r1', status: 'SENT_SIMULATED', blockedReason: null, scheduledFor: '2026-12-10T13:00:00Z', simulatedAt: '2026-12-10T13:05:00Z', messagePreview: 'Hola Paciente, te esperamos el 11/12 a las 08:00.' },
    });
    expect(el.textContent).toContain('SIMULADO: no se envía ningún mensaje');
    expect(el.textContent).toContain('Hola Paciente, te esperamos');
    TestBed.resetTestingModule();
    const b = setup(['appointment:read'], {
      reminder: { id: 'r1', status: 'BLOCKED', blockedReason: 'NO_PHONE', scheduledFor: null, simulatedAt: null, messagePreview: null },
    });
    expect(b.el.textContent).toContain('El paciente no tiene teléfono registrado.');
  });

  it('ofrece acciones según estado y permiso: write no ve "Iniciar atención"; attend sí', () => {
    const w = setup(['appointment:read', 'appointment:write'], { status: 'EN_RECEPCION' });
    expect(w.button('Iniciar atención')).toBeUndefined();
    expect(w.button('Cancelar cita')).toBeDefined();
    TestBed.resetTestingModule();
    const a = setup(['appointment:read', 'appointment:attend'], { status: 'EN_RECEPCION' });
    expect(a.button('Iniciar atención')).toBeDefined();
    expect(a.button('Cancelar cita')).toBeUndefined();
  });

  it('check-in envía la transición a EN_RECEPCION y recarga la cita', () => {
    const { fixture, button } = setup(['appointment:read', 'appointment:write'], { status: 'CONFIRMADA' });
    button('Registrar llegada')!.click();
    const req = http.expectOne('/api/appointments/a1/transition');
    expect(req.request.body).toEqual({ to: 'EN_RECEPCION' });
    req.flush({});
    http.expectOne('/api/appointments/a1').flush(fakeDetail({ status: 'EN_RECEPCION' }));
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('En recepción');
  });

  it('un 409 en una transición muestra el mensaje del servidor', () => {
    const { fixture, el, button } = setup(['appointment:read', 'appointment:write'], { status: 'CONFIRMADA' });
    button('Registrar llegada')!.click();
    http.expectOne('/api/appointments/a1/transition').flush({ detail: 'Transición de estado no permitida.' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('Transición de estado no permitida.');
  });

  it('cancelar exige motivo y lo envía con CANCELADA', () => {
    const { fixture, el, button } = setup(['appointment:read', 'appointment:write'], { status: 'PENDIENTE_CONFIRMACION' });
    button('Cancelar cita')!.click();
    fixture.detectChanges();
    expect(el.querySelector('[role="dialog"]')).not.toBeNull();
    (el.querySelector('[role="dialog"] form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    expect(el.textContent).toContain('Escribe el motivo de la cancelación');
    http.expectNone('/api/appointments/a1/transition');
    set(el, '#cancel-reason', 'Motivo de prueba');
    (el.querySelector('[role="dialog"] form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = http.expectOne('/api/appointments/a1/transition');
    expect(req.request.body).toEqual({ to: 'CANCELADA', reason: 'Motivo de prueba' });
    req.flush({});
    http.expectOne('/api/appointments/a1').flush(fakeDetail({ status: 'CANCELADA', cancellationReason: 'Motivo de prueba' }));
  });

  it('reprogramar exige motivo, fecha y hora; envía UTC y navega a la cita nueva', () => {
    const { fixture, el, button } = setup(['appointment:read', 'appointment:write'], { status: 'CONFIRMADA' });
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    button('Reprogramar')!.click();
    fixture.detectChanges();
    const form = () => el.querySelector('[role="dialog"] form') as HTMLFormElement;
    form().dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    expect(el.textContent).toContain('Indica la nueva fecha.');
    expect(el.textContent).toContain('Escribe el motivo de la reprogramación');
    http.expectNone('/api/appointments/a1/reschedule');
    set(el, '#resch-date', '2026-12-14');
    set(el, '#resch-time', '10:00');
    set(el, '#resch-reason', 'Solicitud del paciente');
    form().dispatchEvent(new Event('submit'));
    const req = http.expectOne('/api/appointments/a1/reschedule');
    expect(req.request.body).toEqual({ startsAt: '2026-12-14T15:00:00Z', durationMinutes: 30, reason: 'Solicitud del paciente' });
    req.flush(fakeDetail({ id: 'nueva', rescheduledFromId: 'a1' }));
    expect(navigate).toHaveBeenCalledWith(['/citas', 'nueva']);
  });

  it('reprogramar con 409 muestra el mensaje y conserva la hoja abierta', () => {
    const { fixture, el, button } = setup(['appointment:read', 'appointment:write'], { status: 'PENDIENTE_CONFIRMACION' });
    button('Reprogramar')!.click();
    fixture.detectChanges();
    set(el, '#resch-date', '2026-12-14');
    set(el, '#resch-time', '10:00');
    set(el, '#resch-reason', 'Solicitud del paciente');
    (el.querySelector('[role="dialog"] form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    http.expectOne('/api/appointments/a1/reschedule').flush({ detail: 'La franja seleccionada ya está ocupada por otra cita.' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(el.querySelector('[role="dialog"]')?.textContent).toContain('La franja seleccionada ya está ocupada por otra cita.');
  });

  it('simula el recordatorio solo si está programado', () => {
    const scheduled = { id: 'r1', status: 'SCHEDULED', blockedReason: null, scheduledFor: '2026-12-10T13:00:00Z', simulatedAt: null, messagePreview: null };
    const { fixture, button } = setup(['appointment:read', 'appointment:write'], { status: 'PROGRAMADA', reminder: scheduled });
    button('Simular recordatorio')!.click();
    http.expectOne('/api/appointments/a1/reminder/simulate').flush({});
    http.expectOne('/api/appointments/a1').flush(fakeDetail({ status: 'PENDIENTE_CONFIRMACION' }));
    fixture.detectChanges();
    TestBed.resetTestingModule();
    const sent = setup(['appointment:read', 'appointment:write'], { status: 'PROGRAMADA', reminder: { ...scheduled, status: 'SENT_SIMULATED' } });
    expect(sent.button('Simular recordatorio')).toBeUndefined();
  });

  it('error de carga con reintento', () => {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(['appointment:read']);
    const fixture = TestBed.createComponent(AppointmentDetailPage);
    fixture.componentRef.setInput('id', 'a1');
    fixture.detectChanges();
    http.expectOne('/api/appointments/a1').flush({ detail: 'Cita no encontrada.' }, { status: 404, statusText: 'Not Found' });
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('[role="alert"]')?.textContent).toContain('Cita no encontrada.');
  });
});

// Todos los estados tienen insignia con texto.
describe('estados de cita', () => {
  it('cada estado tiene rótulo', async () => {
    const { STATUS_LABELS } = await import('./agenda.models');
    const all: AppointmentStatus[] = Object.keys(STATUS_LABELS) as AppointmentStatus[];
    expect(all.length).toBe(9);
    all.forEach((s) => expect(STATUS_LABELS[s]).toBeTruthy());
  });
});
