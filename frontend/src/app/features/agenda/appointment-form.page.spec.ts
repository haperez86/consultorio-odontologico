import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { signInWith } from '../../core/auth/testing';
import { AppointmentFormPage } from './appointment-form.page';
import { fakeAppointment } from './testing';

const SERVICES = [
  { id: 's1', name: 'Limpieza de prueba', suggestedDurationMinutes: 45, active: true },
  { id: 's2', name: 'Servicio sin duración', suggestedDurationMinutes: null, active: true },
];
const PATIENT = { id: 'p1', firstName: 'Paciente', lastName: 'Prueba', documentType: 'CC', documentNumber: '0001', status: 'ACTIVE' };

describe('AppointmentFormPage', () => {
  let http: HttpTestingController;

  function setup(inputs: Record<string, string> = {}, permissions = ['appointment:write', 'appointment:read', 'patient:read']) {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(AppointmentFormPage);
    for (const [k, v] of Object.entries(inputs)) {
      fixture.componentRef.setInput(k, v);
    }
    fixture.detectChanges();
    http.expectOne('/api/services?active=true').flush(SERVICES);
    http.expectOne((r) => r.url === '/api/appointments').flush([]);
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  const set = (el: HTMLElement, selector: string, value: string, event = 'input') => {
    const input = el.querySelector(selector) as HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement;
    input.value = value;
    input.dispatchEvent(new Event(event));
  };

  async function pickPatient(fixture: ReturnType<typeof setup>['fixture'], el: HTMLElement) {
    set(el, '#appt-patient-q', 'prueba');
    (el.querySelector('.search-row button') as HTMLElement).click();
    const req = http.expectOne((r) => r.url === '/api/patients');
    expect(req.request.params.get('status')).toBe('ACTIVE');
    req.flush({ items: [PATIENT], page: 0, size: 10, totalElements: 1, totalPages: 1 });
    fixture.detectChanges();
    (el.querySelector('.result') as HTMLElement).click();
    fixture.detectChanges();
  }

  afterEach(() => http.verify());

  it('precarga fecha, hora y duración elegidas en el calendario (?fecha&hora&duracion) y conserva esa duración al elegir servicio', () => {
    const { fixture, el } = setup({ fecha: '2026-12-14', hora: '10:15', duracion: '75' });
    expect((el.querySelector('#appt-date') as HTMLInputElement).value).toBe('2026-12-14');
    expect((el.querySelector('#appt-time') as HTMLInputElement).value).toBe('10:15');
    expect((el.querySelector('#appt-duration') as HTMLInputElement).value).toBe('75');
    set(el, '#appt-service', 's1', 'change');
    fixture.detectChanges();
    expect((el.querySelector('#appt-duration') as HTMLInputElement).value).toBe('75');
  });

  it('ignora valores de preselección inválidos', () => {
    const { el } = setup({ fecha: 'mañana', hora: '25', duracion: '2' });
    expect((el.querySelector('#appt-time') as HTMLInputElement).value).toBe('');
    expect((el.querySelector('#appt-duration') as HTMLInputElement).value).toBe('');
  });

  it('busca y elige un paciente activo; precarga la duración sugerida del servicio', async () => {
    const { fixture, el } = setup();
    await pickPatient(fixture, el);
    expect(el.querySelector('.selected-patient')?.textContent).toContain('Paciente Prueba');
    set(el, '#appt-service', 's1', 'change');
    fixture.detectChanges();
    expect((el.querySelector('#appt-duration') as HTMLInputElement).value).toBe('45');
    expect(el.textContent).toContain('Duración sugerida del servicio: 45 min.');
    expect(el.textContent).toContain('no escribas información clínica');
  });

  it('exige paciente, hora, y servicio o motivo; y duración si el servicio no tiene sugerida', async () => {
    const { fixture, el } = setup();
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    expect(el.textContent).toContain('Selecciona un paciente.');
    expect(el.textContent).toContain('Indica la hora.');
    expect(el.textContent).toContain('Selecciona un servicio o escribe el motivo.');
    await pickPatient(fixture, el);
    set(el, '#appt-service', 's2', 'change');
    set(el, '#appt-time', '09:00');
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    expect(el.textContent).toContain('Indica la duración');
  });

  it('guarda con hora local convertida a UTC y navega al detalle', async () => {
    const { fixture, el } = setup();
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    await pickPatient(fixture, el);
    set(el, '#appt-service', 's1', 'change');
    set(el, '#appt-date', '2026-12-11');
    set(el, '#appt-date', '2026-12-11', 'change');
    http.expectOne((r) => r.url === '/api/appointments').flush([]);
    set(el, '#appt-time', '08:30');
    set(el, '#appt-notes', 'Nota administrativa de prueba');
    fixture.detectChanges();
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = http.expectOne('/api/appointments');
    expect(req.request.body).toEqual({
      patientId: 'p1', serviceId: 's1', reason: null, startsAt: '2026-12-11T13:30:00Z',
      durationMinutes: 45, adminNotes: 'Nota administrativa de prueba',
    });
    req.flush(fakeAppointment({ id: 'nueva' }));
    expect(navigate).toHaveBeenCalledWith(['/citas', 'nueva']);
  });

  it('409 de franja ocupada: muestra el mensaje del servidor y permite cambiar la hora', async () => {
    const { fixture, el } = setup();
    await pickPatient(fixture, el);
    set(el, '#appt-reason', 'Control de prueba');
    set(el, '#appt-time', '08:30');
    set(el, '#appt-duration', '30');
    fixture.detectChanges();
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    http.expectOne('/api/appointments').flush(
      { detail: 'La franja seleccionada ya está ocupada por otra cita.' },
      { status: 409, statusText: 'Conflict' },
    );
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('La franja seleccionada ya está ocupada por otra cita.');
    const time = el.querySelector('#appt-time') as HTMLInputElement;
    expect(time.disabled).toBe(false);
    expect(time.getAttribute('aria-invalid')).toBe('true');
  });

  it('muestra las franjas ocupadas del día elegido', () => {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(['appointment:write', 'appointment:read']);
    const fixture = TestBed.createComponent(AppointmentFormPage);
    fixture.detectChanges();
    http.expectOne('/api/services?active=true').flush([]);
    http.expectOne((r) => r.url === '/api/appointments').flush([
      fakeAppointment(),
      fakeAppointment({ id: 'x', status: 'CANCELADA' }),
    ]);
    fixture.detectChanges();
    const items = (fixture.nativeElement as HTMLElement).querySelectorAll('.busy li');
    expect(items.length).toBe(1);
    expect(items[0].textContent).toContain('08:00 – 08:30');
  });

  it('precarga el paciente de ?patientId= y rechaza uno inactivo', () => {
    const { el } = (() => {
      TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
      http = TestBed.inject(HttpTestingController);
      signInWith(['appointment:write', 'patient:read']);
      const fixture = TestBed.createComponent(AppointmentFormPage);
      fixture.componentRef.setInput('patientId', 'p1');
      fixture.detectChanges();
      http.expectOne('/api/services?active=true').flush([]);
      http.expectOne('/api/patients/p1').flush({ ...PATIENT, status: 'INACTIVE' });
      http.expectOne((r) => r.url === '/api/appointments').flush([]);
      fixture.detectChanges();
      return { el: fixture.nativeElement as HTMLElement };
    })();
    expect(el.textContent).toContain('El paciente está inactivo');
    expect(el.querySelector('.selected-patient')).toBeNull();
  });
});
